package com.jarvis.openbot

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/** Escucha una frase con el reconocedor de Android. Devuelve null si no entendió nada. */
class Listener(private val activity: Activity) {
    private var sr: SpeechRecognizer? = null

    suspend fun listen(onLevel: (Float) -> Unit = {}, onPartial: (String) -> Unit = {}): String? =
        suspendCancellableCoroutine { cont ->
            if (!SpeechRecognizer.isRecognitionAvailable(activity)) { cont.resume(null); return@suspendCancellableCoroutine }
            val r = sr ?: SpeechRecognizer.createSpeechRecognizer(activity).also { sr = it }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) = onLevel(rmsdB)
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) { if (cont.isActive) cont.resume(null) }
                override fun onResults(results: Bundle?) {
                    val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (cont.isActive) cont.resume(best?.takeIf { it.isNotBlank() })
                }
                override fun onPartialResults(partial: Bundle?) {
                    partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val lang = if (Locale.getDefault().language == "es") Locale.getDefault().toLanguageTag() else "es-ES"
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
            cont.invokeOnCancellation { runCatching { r.cancel() } }
        }

    fun cancel() { runCatching { sr?.cancel() } }
    fun destroy() { runCatching { sr?.destroy() }; sr = null }
}

/** "me llamo mikael" -> "Mikael". */
fun cleanName(said: String): String {
    var s = said.trim().lowercase()
    s = s.replace(Regex("^(hola[, ]+)?(me llamo|mi nombre es|yo soy|soy|se llama|su nombre es|es|llámalo|llamalo)\\s+"), "")
    s = s.replace(Regex("[.,!?¡¿]"), "").trim()
    return s.split(Regex("\\s+")).filter { it.isNotBlank() }.take(2)
        .joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }
}

/** Descarga del modelo de voz offline en segundo plano (sobrevive a cambiar de pantalla). */
object VoiceDownload {
    @Volatile var progress = -1; private set
    @Volatile var error: String? = null; private set
    @Volatile var running = false; private set
    var onChange: (() -> Unit)? = null

    fun ensure(ctx: android.content.Context) {
        if (running || VoskModel.isReady(ctx)) return
        running = true; error = null; progress = 0
        val app = ctx.applicationContext
        JarvisApp.scope.launch {
            runCatching { VoskModel.download(app) { p -> progress = p; notifyChange() } }
                .onFailure { error = it.message ?: "sin internet" }
            running = false
            notifyChange()
        }
    }

    private fun notifyChange() { android.os.Handler(android.os.Looper.getMainLooper()).post { onChange?.invoke() } }
}
