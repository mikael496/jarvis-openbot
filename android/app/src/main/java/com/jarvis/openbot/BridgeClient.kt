package com.jarvis.openbot

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class BridgeException(val status: Int, val speech: String) : Exception(speech)

/** Habla con el Jarvis Bridge que corre junto a OpenBot en tu servidor. */
class BridgeClient(private val base: String, private val token: String) {

    private fun request(method: String, path: String, body: JSONObject?): String {
        if (base.isBlank()) throw BridgeException(0, "Falta configurar el servidor en la app.")
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val speech = runCatching { JSONObject(text).optString("speech").ifBlank { JSONObject(text).optString("error") } }
                    .getOrNull().orEmpty().ifBlank { "El servidor respondió con error $code." }
                throw BridgeException(code, speech)
            }
            return text
        } catch (e: BridgeException) {
            throw e
        } catch (e: Exception) {
            throw BridgeException(0, "No pude conectar con el servidor.")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun agents(): List<String> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "/agents", null))
        (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
    }

    suspend fun auth(passphrase: String): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(request("POST", "/auth", JSONObject().put("passphrase", passphrase)))
    }

    /** Devuelve {status: done|pending, speech, actions[], agentId?, deliveryId?} */
    suspend fun ask(agent: String, text: String, phoneData: String? = null): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("session", Session.id)
            .put("agent", agent)
            .put("text", text)
        if (phoneData != null) body.put("phoneData", phoneData)
        JSONObject(request("POST", "/ask", body))
    }

    suspend fun result(agentId: String, deliveryId: String): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(
            request(
                "POST", "/result",
                JSONObject().put("session", Session.id).put("agentId", agentId).put("deliveryId", deliveryId)
            )
        )
    }

    /** ask + esperar hasta que el agente termine (puede tardar si usa herramientas). */
    suspend fun askAndWait(agent: String, text: String, phoneData: String? = null, onPending: (String) -> Unit = {}): JSONObject {
        var r = ask(agent, text, phoneData)
        var rounds = 0
        while (r.optString("status") == "pending" && rounds < 24) { // ~10 min máx.
            r.optString("speech").takeIf { it.isNotBlank() }?.let(onPending)
            r = result(r.getString("agentId"), r.getString("deliveryId"))
            rounds++
        }
        return r
    }
}
