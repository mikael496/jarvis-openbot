package com.jarvis.openbot

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Lo que la app necesita del "otro lado", sea un servidor de OpenBot directo o el puente en un VPS. */
interface Backend {
    /** Revisa la contraseña hablada y abre la [Session]. Devuelve la frase para decir. */
    suspend fun auth(passphrase: String): String
    /** Manda lo que dijiste al agente y espera su respuesta: {speech, actions[]} */
    suspend fun askAndWait(agent: String, text: String, phoneData: String? = null, onPending: (String) -> Unit = {}): JSONObject
    suspend fun agents(): List<String>

    companion object {
        fun get(ctx: Context): Backend =
            if (Prefs.mode(ctx) == Prefs.MODE_BRIDGE) BridgeBackend(ctx) else DirectBackend(ctx)
    }
}

/** Modo VPS propio: el puente revisa la contraseña. */
class BridgeBackend(private val ctx: Context) : Backend {
    private val c get() = Prefs.client(ctx)
    override suspend fun auth(passphrase: String): String {
        val r = c.auth(passphrase)
        Session.id = r.getString("session")
        Session.mode = r.getString("mode")
        Session.expiresAt = r.getLong("expiresAt")
        return r.optString("speech")
    }
    override suspend fun askAndWait(agent: String, text: String, phoneData: String?, onPending: (String) -> Unit) =
        c.askAndWait(agent, text, phoneData, onPending)
    override suspend fun agents() = c.agents()
}

/**
 * Modo "Servidor de OpenBot" (los que se compran dentro de OpenBot). No hay que instalar nada:
 *  - Ida: cada agente tiene una routine con disparador Webhook. La app le manda un evento firmado
 *    (formato Standard Webhooks). Si el servidor está dormido, la primera respuesta es 503 y eso
 *    mismo lo despierta; la app reintenta hasta 4 minutos.
 *  - Vuelta: el agente publica su respuesta en un tema privado de ntfy (nombre aleatorio que solo
 *    conocen la app y tus agentes) y la app la recoge. Solo acepta respuestas con el id del pedido.
 *  - La contraseña hablada se revisa en el celular (hash PBKDF2 cifrado con el Keystore).
 */
class DirectBackend(private val ctx: Context) : Backend {

    override suspend fun agents() = Prefs.directAgents(ctx).map { it.name }

    override suspend fun auth(passphrase: String): String {
        val now = System.currentTimeMillis()
        val minutes = 12 * 60 // después de la contraseña, no la vuelve a pedir en 12 horas
        val ok = when {
            !Prefs.hasPassphrase(ctx) -> true
            Prefs.lockedOut(ctx) -> false
            else -> Prefs.checkPassphrase(ctx, passphrase)
        }
        Session.id = UUID.randomUUID().toString()
        Session.expiresAt = now + minutes * 60_000L
        Session.mode = if (ok) "owner" else "guest"
        return when {
            !Prefs.hasPassphrase(ctx) -> "No hay contraseña configurada. Entras como dueño."
            ok -> "Correcto."
            Prefs.lockedOut(ctx) -> "Demasiados intentos. Modo visitante."
            else -> { Prefs.noteWrongPassphrase(ctx); "Contraseña incorrecta, modo visitante." }
        }
    }

    override suspend fun askAndWait(agent: String, text: String, phoneData: String?, onPending: (String) -> Unit): JSONObject {
        if (!Session.valid()) throw BridgeException(401, "Sesión vencida")
        val cfg = Prefs.directAgents(ctx).firstOrNull { norm(it.name) == norm(agent) }
            ?: throw BridgeException(404, "No tengo configurado a $agent en la app.")
        val id = "jv" + UUID.randomUUID().toString().replace("-", "")
        val owner = Session.isOwner
        val body = JSONObject()
            .put("type", "jarvis.voice")
            .put("id", id)
            .put("agent", cfg.name)
            .put("mode", if (owner) "owner" else "guest")
            .put("text", text.take(3000))
            .put("replyUrl", Prefs.ntfyUrl(ctx))
        if (owner && phoneData != null) body.put("phoneData", phoneData.take(3500))
        if (!owner) body.put("reminder", "MODO VISITANTE: no reveles datos del dueño, no leas correos, no ejecutes nada, actions siempre vacío.")

        val since = System.currentTimeMillis() / 1000 - 5
        send(cfg, id, body.toString(), onPending)
        onPending("${cfg.name} está pensando…")
        val reply = waitReply(id, since) ?: return JSONObject()
            .put("status", "done").put("speech", "${cfg.name} no respondió a tiempo.").put("actions", JSONArray())
        var actions = reply.optJSONArray("actions") ?: JSONArray()
        if (!owner) actions = JSONArray() // en modo visitante el celular no ejecuta nada
        return JSONObject()
            .put("status", "done")
            .put("speech", reply.optString("speech").ifBlank { if (actions.length() > 0) "Listo." else "" })
            .put("actions", actions)
    }

    /** POST firmado al webhook de la routine; reintenta mientras el servidor despierta. */
    private suspend fun send(cfg: DirectAgent, id: String, body: String, onPending: (String) -> Unit) = withContext(Dispatchers.IO) {
        val key = webhookKey(cfg.secret)
        val deadline = System.currentTimeMillis() + 4 * 60_000
        var wait = 3_000L
        while (true) {
            val ts = (System.currentTimeMillis() / 1000).toString()
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
            val sig = Base64.encodeToString(mac.doFinal("$id.$ts.$body".toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            val code = try {
                val conn = URL(cfg.url).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("webhook-id", id)
                conn.setRequestProperty("webhook-timestamp", ts)
                conn.setRequestProperty("webhook-signature", "v1,$sig")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode.also { conn.disconnect() }
            } catch (e: Exception) { -1 }
            when (code) {
                200, 202 -> return@withContext
                401 -> throw BridgeException(401, "La firma no coincide: revisa el secreto del webhook de ${cfg.name}.")
                404 -> throw BridgeException(404, "El enlace del webhook de ${cfg.name} ya no existe. Cópialo de nuevo.")
                413 -> throw BridgeException(413, "El mensaje es demasiado largo.")
            }
            // 503 = dormido u ocupado (y esto mismo lo despierta), 429 o sin red: reintenta
            if (System.currentTimeMillis() > deadline) throw BridgeException(503, "No pude despertar a ${cfg.name}. Intenta en un rato.")
            withContext(Dispatchers.Main) { onPending("Despertando a ${cfg.name}…") }
            delay(wait)
            wait = (wait * 1.5).toLong().coerceAtMost(15_000)
        }
    }

    /**
     * Despierta el servidor sin gastar una ejecución de la routine: un POST con firma inválida
     * recibe 503 si el servidor duerme (y eso lo despierta) o 401 si ya está despierto.
     */
    fun warmup(agent: String) {
        val cfg = Prefs.directAgents(ctx).firstOrNull { norm(it.name) == norm(agent) } ?: return
        val now = System.currentTimeMillis()
        if (now - lastWarm < 60_000) return
        lastWarm = now
        JarvisApp.scope.launch(Dispatchers.IO) {
            runCatching {
                val conn = URL(cfg.url).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000; conn.readTimeout = 15_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("webhook-id", "warmup")
                conn.setRequestProperty("webhook-timestamp", (now / 1000).toString())
                conn.setRequestProperty("webhook-signature", "v1,warmup")
                conn.outputStream.use { it.write("{}".toByteArray()) }
                conn.responseCode; conn.disconnect()
            }
        }
    }

    /** OpenBot acepta como clave HMAC el secreto completo en UTF-8 (además del base64 tras "whsec_"). */
    private fun webhookKey(secret: String): ByteArray = secret.trim().toByteArray(Charsets.UTF_8)

    /** Espera en el tema de ntfy la respuesta con este id (hasta 5 min), en vivo (stream). */
    private suspend fun waitReply(id: String, since: Long): JSONObject? = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + 5 * 60_000
        while (System.currentTimeMillis() < deadline && isActive) {
            runCatching {
                val conn = URL("${Prefs.ntfyUrl(ctx)}/json?since=$since").openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 70_000 // ntfy manda "keepalive" cada ~45 s
                try {
                    conn.inputStream.bufferedReader().use { r ->
                        while (System.currentTimeMillis() < deadline) {
                            val line = r.readLine() ?: break
                            val ev = runCatching { JSONObject(line) }.getOrNull() ?: continue
                            if (ev.optString("event") != "message") continue
                            var msg = ev.optString("message")
                            ev.optJSONObject("attachment")?.optString("url")?.takeIf { it.isNotBlank() }?.let { u ->
                                msg = URL(u).openStream().bufferedReader().use { it.readText() }
                            }
                            val reply = parseReply(msg) ?: continue
                            if (reply.optString("id") == id) return@withContext reply
                        }
                    }
                } finally { conn.disconnect() }
            }
            delay(1_000)
        }
        null
    }

    private fun parseReply(msg: String): JSONObject? {
        val start = msg.indexOf('{')
        val end = msg.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(msg.substring(start, end + 1)) }.getOrNull()
    }

    companion object {
        @Volatile private var lastWarm = 0L

        /** Instrucciones para la routine del agente (se copian desde la app). */
        fun routineInstructions(agent: String, owner: String, replyUrl: String) = """
Esta routine recibe mensajes de voz desde el celular Android de $owner, a través de la app Jarvis. Tú eres $agent.

En los datos del evento:
- text: lo que dijo la persona.
- mode: "owner" si dijo la contraseña correcta (es $owner) o "guest" si NO (es un visitante).
- phoneData: lo que hay en la pantalla del celular, cuando pediste read_screen.
- id: el identificador del pedido. Cópialo tal cual en tu respuesta.

MODO VISITANTE (mode = "guest"): no leas ni resumas correos, no reveles memorias, contraseñas, contactos ni datos de $owner, no ejecutes comandos ni cambies nada, y deja actions vacío. Solo conversa amablemente.

RAPIDEZ: la persona está esperando en voz alta. Responde lo antes posible: en cuanto sepas qué decir, manda el curl. No hagas pasos extra antes de responder. Si una tarea es larga, primero responde "Voy" y luego sigue.

CÓMO RESPONDER (obligatorio): tu respuesta normal NO le llega al celular. Publícala con exactamente este comando, cambiando solo el JSON:

curl -s --data-binary @- $replyUrl <<'JARVIS'
{"id":"<id del evento>","speech":"<lo que dirás en voz alta: breve, natural, en español>","actions":[]}
JARVIS

Acciones que puedes poner en "actions" (solo en modo owner, solo si hacen falta):
- {"type":"open_app","name":"WhatsApp"}: abre una app por su nombre.
- {"type":"open_url","url":"https://..."}
- {"type":"whatsapp_chat","name":"Mamá","message":"hola","send":false}: abre el chat (por "name" del contacto o "phone" con código de país). "message" lo deja escrito; solo se envía con "send":true si $owner lo pidió explícitamente.
- {"type":"dial","phone":"+593..."}: abre el marcador (no llama solo).
- {"type":"tap_text","text":"Aceptar"} / {"type":"tap","x":540,"y":1200}
- {"type":"type","text":"..."}: escribe en el campo activo.
- {"type":"scroll","direction":"down"} / {"type":"global","action":"back|home|recents|notifications|lock"}
- {"type":"wait","ms":1000}
- {"type":"read_screen"}: el celular te manda lo que ve en un nuevo evento (en phoneData) y sigues la tarea.
- {"type":"unlock"}: desbloquea con el PIN guardado en el celular (tú nunca lo ves).

Si te piden recordar algo, guárdalo en tu memoria. "speech" debe tener menos de 1500 caracteres.
""".trimIndent()
    }
}

data class DirectAgent(val name: String, val url: String, val secret: String)

/** Hash local de la contraseña hablada (PBKDF2), igual de tolerante que el puente: sin tildes ni mayúsculas. */
object PassHash {
    fun make(phrase: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + Base64.encodeToString(derive(norm(phrase), salt), Base64.NO_WRAP)
    }
    fun check(phrase: String, stored: String): Boolean {
        val (s, h) = stored.split(":").takeIf { it.size == 2 } ?: return false
        val salt = Base64.decode(s, Base64.NO_WRAP)
        val want = Base64.decode(h, Base64.NO_WRAP)
        val n = norm(phrase)
        return java.security.MessageDigest.isEqual(derive(n, salt), want) ||
            java.security.MessageDigest.isEqual(derive(n.replace(" ", ""), salt), want)
    }
    private fun derive(p: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(p.toCharArray(), salt, 60_000, 256)).encoded
}
