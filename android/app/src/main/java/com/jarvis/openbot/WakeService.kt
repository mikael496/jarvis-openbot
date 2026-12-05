package com.jarvis.openbot

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Servicio en primer plano que escucha SOLO frases como "oye Jorge" / "hey Claudia"
 * con un reconocedor offline (Vosk) limitado a esas frases. El audio no sale del celular.
 * Al detectar un nombre, abre la "isla" con ese agente.
 */
class WakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var names: Map<String, String> = emptyMap() // "jorge" -> "Jorge"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); instance = this }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground("Di \"oye\" + el nombre de tu agente")
        when (intent?.action) {
            ACTION_PAUSE -> stopListening()
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            else -> scope.launch { startListening() }
        }
        return START_STICKY
    }

    private fun startInForeground(text: String) {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, JarvisApp.CH_LISTEN)
            .setSmallIcon(R.drawable.ic_jarvis)
            .setContentTitle("Jarvis está escuchando")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private suspend fun startListening() {
        if (speech != null) return
        val dir = VoskModel.modelDir(this)
        if (dir == null) {
            startInForeground("Falta descargar el modelo de voz: abre la app")
            return
        }
        // Lista de agentes: del servidor si se puede, si no la última guardada
        val agentList = if (Prefs.mode(this) == Prefs.MODE_DIRECT) Prefs.agents(this)
            else runCatching { Prefs.client(this).agents().also { Prefs.saveAgents(this, it) } }
                .getOrElse { Prefs.agents(this) }
        if (agentList.isEmpty()) {
            startInForeground("No hay agentes: revisa la conexión en la app")
            return
        }
        names = agentList.associateBy { wakeName(it) }

        // Además de "oye <nombre>", palabras comunes que "absorben" la conversación normal:
        // así la charla de alrededor no se confunde con el nombre del agente.
        val grammar = JSONArray()
        for (n in names.keys) {
            PREFIXES.forEach { p -> grammar.put("$p $n") }
            if (!Prefs.requirePrefix(this)) grammar.put(n)
        }
        FILLER.filter { it !in names.keys }.forEach { grammar.put(it) }
        grammar.put("[unk]")

        try {
            val m = model ?: withContext(Dispatchers.IO) { Model(dir.absolutePath) }.also { model = it }
            val rec = Recognizer(m, 16000f, grammar.toString()).apply { setWords(true) }
            speech = SpeechService(rec, 16000f).also { it.startListening(listener) }
            startInForeground("Di: " + agentList.joinToString(" · ") { "oye ${wakeName(it)}" })
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar el micrófono", e)
            startInForeground("No pude usar el micrófono: revisa permisos")
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}
        override fun onResult(hypothesis: String?) { check(hypothesis) }
        override fun onFinalResult(hypothesis: String?) { check(hypothesis) }
        override fun onError(exception: Exception?) { Log.e(TAG, "vosk", exception) }
        override fun onTimeout() {}
    }

    private fun check(hypothesis: String?) {
        val json = runCatching { JSONObject(hypothesis ?: "{}") }.getOrNull() ?: return
        val text = json.optString("text")
        if (text.isBlank() || text == "[unk]") return
        // Solo si la frase completa fue "oye <nombre>" (nada antes ni después) y con buena confianza
        val res = json.optJSONArray("result") ?: return
        val words = (0 until res.length()).map { res.getJSONObject(it) }
        val idx = words.indexOfFirst { names.containsKey(norm(it.optString("word"))) }
        if (idx < 0) return
        val hit = names[norm(words[idx].optString("word"))] ?: return
        val hasPrefix = idx == 1 && norm(words[0].optString("word")) in PREFIXES
        if (Prefs.requirePrefix(this) && !hasPrefix) return
        if (words.size > idx + 1 || words.size > 2) return
        if (words.any { it.optDouble("conf", 0.0) < MIN_CONF }) return
        Log.i(TAG, "Wake: $text -> $hit")
        stopListening() // suelta el micrófono para la conversación
        launchIsland(this, hit)
    }

    private fun stopListening() {
        speech?.let { runCatching { it.stop(); it.shutdown() } }
        speech = null
    }

    override fun onDestroy() {
        stopListening()
        model?.close()
        model = null
        scope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "JarvisWake"
        private const val NOTIF_ID = 1
        private const val WAKE_NOTIF_ID = 2
        const val ACTION_RESUME = "resume"
        const val ACTION_PAUSE = "pause"
        const val ACTION_STOP = "stop"
        val PREFIXES = listOf("oye", "hey", "ey", "ok", "hola")
        private const val MIN_CONF = 0.92
        private val FILLER = listOf(
            "que", "si", "no", "de", "la", "el", "los", "las", "y", "a", "en", "es", "un", "una", "por", "para",
            "con", "pero", "bueno", "vale", "pues", "ya", "eso", "esto", "este", "como", "cuando", "donde",
            "quien", "muy", "mas", "bien", "mal", "hoy", "ahora", "aqui", "mira", "dime", "oiga", "o", "yo",
            "tu", "mi", "me", "te", "se", "lo", "le", "nos", "hay", "fue", "va", "voy", "vamos", "tengo",
            "quiero", "puedo", "hacer", "casa", "gracias", "chao", "hola que tal", "ok",
        )
        @Volatile private var instance: WakeService? = null

        /**
         * Vuelve a escuchar. Si el servicio ya corre, solo reabre el micrófono (sin iniciar un
         * servicio nuevo desde segundo plano, que Android 12+ no permite).
         */
        fun resume(ctx: Context) {
            val s = instance
            if (s != null) s.scope.launch { s.startListening() } else runCatching { start(ctx) }
        }

        val running get() = instance != null

        /** Suelta el micrófono (para la conversación). */
        fun pause() { instance?.stopListening() }

        fun start(ctx: Context, action: String = ACTION_RESUME) {
            val i = Intent(ctx, WakeService::class.java).setAction(action)
            if (action == ACTION_STOP) ctx.startService(i) else ctx.startForegroundService(i)
        }

        /** Abre la isla. Con pantalla bloqueada o app en segundo plano usa una notificación full-screen. */
        fun launchIsland(ctx: Context, agent: String) {
            val i = Intent(ctx, AssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(AssistantActivity.EXTRA_AGENT, agent)
            val pi = PendingIntent.getActivity(
                ctx, agent.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(ctx, JarvisApp.CH_WAKE)
                .setSmallIcon(R.drawable.ic_jarvis)
                .setContentTitle(agent)
                .setContentText("Te escucho…")
                .setCategory(Notification.CATEGORY_CALL)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .setTimeoutAfter(8_000)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(WAKE_NOTIF_ID, n)
            runCatching { ctx.startActivity(i) }
        }

        fun cancelWakeNotification(ctx: Context) =
            ctx.getSystemService(NotificationManager::class.java).cancel(WAKE_NOTIF_ID)
    }
}
