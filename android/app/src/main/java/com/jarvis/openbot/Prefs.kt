package com.jarvis.openbot

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import java.text.Normalizer

/**
 * Todo lo sensible (URL, token, PIN) se guarda cifrado con una llave del Android Keystore.
 * El PIN de desbloqueo NUNCA sale del celular: el servidor solo manda la acción "unlock".
 */
object Prefs {
    @Volatile private var cached: SharedPreferences? = null

    private fun p(ctx: Context): SharedPreferences = cached ?: synchronized(this) {
        cached ?: run {
            val key = MasterKey.Builder(ctx.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx.applicationContext, "jarvis_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ).also { cached = it }
        }
    }

    fun serverUrl(ctx: Context) = p(ctx).getString("server", "")!!.trimEnd('/')
    fun appToken(ctx: Context) = p(ctx).getString("token", "")!!
    fun pin(ctx: Context) = p(ctx).getString("pin", "")!!
    fun requirePrefix(ctx: Context) = p(ctx).getBoolean("requirePrefix", true)

    fun save(ctx: Context, server: String, token: String, pin: String, requirePrefix: Boolean) {
        p(ctx).edit()
            .putString("server", server.trim())
            .putString("token", token.trim())
            .putString("pin", pin.filter { it.isDigit() })
            .putBoolean("requirePrefix", requirePrefix)
            .apply()
    }

    // ---------- modo ----------
    const val MODE_DIRECT = "direct"   // servidor comprado en OpenBot (webhooks + ntfy)
    const val MODE_BRIDGE = "bridge"   // VPS propio con Jarvis Bridge
    fun mode(ctx: Context) = p(ctx).getString("mode", MODE_DIRECT)!!
    fun setMode(ctx: Context, m: String) = p(ctx).edit().putString("mode", m).apply()

    // ---------- primer arranque / encendido ----------
    fun setupDone(ctx: Context) = p(ctx).getBoolean("setupDone", false)
    fun setSetupDone(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("setupDone", v).apply()
    fun enabled(ctx: Context) = p(ctx).getBoolean("enabled", true)
    fun setEnabled(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("enabled", v).apply()

    fun ownerName(ctx: Context) = p(ctx).getString("owner", "")!!
    fun setOwnerName(ctx: Context, n: String) = p(ctx).edit().putString("owner", n.trim()).apply()

    // ---------- canal de respuestas (ntfy) ----------
    fun ntfyServer(ctx: Context) = p(ctx).getString("ntfyServer", "https://ntfy.sh")!!.trimEnd('/')
    fun setNtfyServer(ctx: Context, s: String) =
        p(ctx).edit().putString("ntfyServer", s.trim().ifBlank { "https://ntfy.sh" }).apply()
    fun ntfyTopic(ctx: Context): String {
        p(ctx).getString("ntfyTopic", null)?.let { return it }
        val abc = "abcdefghijkmnopqrstuvwxyz23456789"
        val rnd = java.security.SecureRandom()
        val t = "jarvis-" + (1..26).map { abc[rnd.nextInt(abc.length)] }.joinToString("")
        p(ctx).edit().putString("ntfyTopic", t).apply()
        return t
    }
    fun ntfyUrl(ctx: Context) = "${ntfyServer(ctx)}/${ntfyTopic(ctx)}"

    // ---------- contraseña hablada local ----------
    fun hasPassphrase(ctx: Context) = p(ctx).getString("passHash", "")!!.isNotBlank()
    fun setPassphrase(ctx: Context, phrase: String) = p(ctx).edit().putString("passHash", PassHash.make(phrase)).apply()
    fun checkPassphrase(ctx: Context, phrase: String) = PassHash.check(phrase, p(ctx).getString("passHash", "")!!)
    fun lockedOut(ctx: Context): Boolean {
        val since = System.currentTimeMillis() - 10 * 60_000
        return (p(ctx).getStringSet("wrong", emptySet())!!).count { it.toLong() > since } >= 5
    }
    fun noteWrongPassphrase(ctx: Context) {
        val since = System.currentTimeMillis() - 10 * 60_000
        val set = p(ctx).getStringSet("wrong", emptySet())!!.filter { it.toLong() > since }.toMutableSet()
        set += System.currentTimeMillis().toString()
        p(ctx).edit().putStringSet("wrong", set).apply()
    }

    // ---------- agentes del modo directo ----------
    fun directAgents(ctx: Context): List<DirectAgent> {
        val arr = JSONArray(p(ctx).getString("directAgents", "[]")!!)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            DirectAgent(o.getString("name"), o.getString("url"), o.getString("secret"))
        }
    }
    fun saveDirectAgents(ctx: Context, list: List<DirectAgent>) {
        val arr = JSONArray()
        list.forEach { arr.put(org.json.JSONObject().put("name", it.name).put("url", it.url).put("secret", it.secret)) }
        p(ctx).edit().putString("directAgents", arr.toString()).apply()
    }

    /** Nombres de agentes según el modo. */
    fun agents(ctx: Context): List<String> =
        if (mode(ctx) == MODE_DIRECT) directAgents(ctx).map { it.name } else bridgeAgents(ctx)

    fun bridgeAgents(ctx: Context): List<String> {
        val raw = p(ctx).getString("agents", "[]")!!
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { arr.getString(it) }
    }

    fun saveAgents(ctx: Context, names: List<String>) {
        p(ctx).edit().putString("agents", JSONArray(names).toString()).apply()
    }

    fun client(ctx: Context) = BridgeClient(serverUrl(ctx), appToken(ctx))
}

/** Sesión de voz: dura lo que diga el servidor (15 min por defecto). */
object Session {
    var id: String? = null
    var mode: String = "guest"
    var expiresAt: Long = 0
    fun valid() = id != null && System.currentTimeMillis() < expiresAt - 5_000
    fun clear() { id = null; expiresAt = 0 }
    val isOwner get() = valid() && mode == "owner"
}

fun norm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9ñ ]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/** "Claudia María" -> "claudia" (lo que se dice después de "oye"). */
fun wakeName(agent: String) = norm(agent).split(" ").first()
