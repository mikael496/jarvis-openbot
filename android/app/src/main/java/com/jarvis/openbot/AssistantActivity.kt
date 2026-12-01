package com.jarvis.openbot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.util.Locale
import kotlin.coroutines.resume

/**
 * La conversación, mostrada como una isla arriba de la pantalla (también con el celular bloqueado).
 *   1. Si no hay sesión: pide la contraseña hablada. Incorrecta = modo visitante.
 *   2. Escucha lo que pides, se lo manda al agente en tu servidor y lee la respuesta.
 *   3. Si el agente pidió acciones (abrir WhatsApp, tocar, etc.), las ejecuta.
 */
class AssistantActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var island: IslandView
    private var recognizer: SpeechRecognizer? = null
    private var agent = ""
    private var handedOff = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.TOP)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or      // lo de abajo sigue tocable
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        island = IslandView(this)
        val root = FrameLayout(this)
        val topMargin = (6 * resources.displayMetrics.density).toInt()
        root.addView(island, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { this.topMargin = topMargin })
        setContentView(root)

        island.setOnClickListener { island.expanded = !island.expanded }
        island.setOnLongClickListener { endConversation(); true }

        start(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        start(intent)
    }

    private fun start(i: Intent) {
        agent = i.getStringExtra(EXTRA_AGENT) ?: Prefs.agents(this).firstOrNull() ?: "Jarvis"
        WakeService.cancelWakeNotification(this)
        val (bmp, color) = Avatars.get(this, agent)
        island.agentName = agent
        island.setAvatar(bmp, color)
        island.mode = IslandView.Mode.THINKING
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch { conversation() }
    }

    private suspend fun say(text: String) {
        island.subtitle = text
        island.mode = IslandView.Mode.BOT
        Speaker.say(text)
        island.mode = IslandView.Mode.THINKING
    }

    private suspend fun conversation() {
        val client = Prefs.client(this)
        try {
            if (!Session.valid()) {
                say("Hola, soy $agent. ¿Cuál es la contraseña?")
                val pass = listen().orEmpty()
                island.subtitle = "Verificando…"
                val r = client.auth(pass)
                Session.id = r.getString("session")
                Session.mode = r.getString("mode")
                Session.expiresAt = r.getLong("expiresAt")
                say(r.optString("speech"))
                if (Session.mode == "owner") say("¿Qué necesitas?") else say("¿En qué te ayudo?")
            } else {
                say(if (Session.isOwner) "Dime." else "Dime, visitante.")
            }

            var silentTurns = 0
            while (true) {
                val text = listen()
                if (text.isNullOrBlank()) {
                    if (++silentTurns >= 2) break
                    continue
                }
                silentTurns = 0
                if (isGoodbye(text)) { say("Listo, aquí estoy si me necesitas."); break }

                island.subtitle = "“$text”"
                island.mode = IslandView.Mode.THINKING
                val r = try {
                    client.askAndWait(agent, text) { q -> island.subtitle = q }
                } catch (e: BridgeException) {
                    if (e.status == 401) { Session.clear(); say("La sesión venció."); start(intent); return }
                    throw e
                }
                say(r.optString("speech"))
                val actions = r.optJSONArray("actions") ?: JSONArray()
                if (actions.length() > 0) {
                    // Las acciones siguen aunque la isla se cierre (por ejemplo al abrir WhatsApp)
                    handedOff = true
                    ActionRunner.run(applicationContext, agent, actions)
                    finish()
                    return
                }
            }
        } catch (e: BridgeException) {
            say(e.speech)
        } catch (e: Exception) {
            say("Algo falló: ${e.message ?: "error desconocido"}")
        }
        endConversation()
    }

    private fun isGoodbye(t: String): Boolean {
        val n = norm(t)
        return n in setOf("adios", "chao", "gracias", "eso es todo", "nada", "nada mas", "listo gracias", "ya") ||
            n.startsWith("adios") || n.startsWith("eso es todo")
    }

    /** Escucha una frase con el reconocedor de Android; las barritas se ponen blancas. */
    private suspend fun listen(): String? = suspendCancellableCoroutine { cont ->
        val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        island.mode = IslandView.Mode.USER
        island.subtitle = "Te escucho…"
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { island.setUserLevel(rmsdB) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { island.mode = IslandView.Mode.THINKING }
            override fun onError(error: Int) {
                island.mode = IslandView.Mode.THINKING
                if (cont.isActive) cont.resume(null)
            }
            override fun onResults(results: Bundle?) {
                island.mode = IslandView.Mode.THINKING
                val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (cont.isActive) cont.resume(best)
            }
            override fun onPartialResults(partial: Bundle?) {
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { island.subtitle = it }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val lang = if (Locale.getDefault().language == "es") Locale.getDefault().toLanguageTag() else "es-ES"
        sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        })
        cont.invokeOnCancellation { runCatching { sr.cancel() } }
    }

    private fun endConversation() {
        Speaker.stop()
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        recognizer?.destroy()
        recognizer = null
        // Si no quedan acciones corriendo, vuelve a escuchar "oye <nombre>"
        if (!handedOff) WakeService.resume(applicationContext)
        super.onDestroy()
    }

    companion object { const val EXTRA_AGENT = "agent" }
}
