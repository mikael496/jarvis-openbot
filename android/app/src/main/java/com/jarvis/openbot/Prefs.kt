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

    fun agents(ctx: Context): List<String> {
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
