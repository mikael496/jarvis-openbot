package com.jarvis.openbot

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Voz del asistente (TextToSpeech de Android, en español). */
object Speaker {
    private var tts: TextToSpeech? = null
    private val ready = CompletableDeferred<Boolean>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                val t = tts!!
                val es = if (Locale.getDefault().language == "es") Locale.getDefault() else Locale("es", "ES")
                if (t.setLanguage(es) < TextToSpeech.LANG_AVAILABLE) t.setLanguage(Locale("es"))
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { id?.let { waiting.remove(it)?.complete(Unit) } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { id?.let { waiting.remove(it)?.complete(Unit) } }
                })
            }
            ready.complete(ok)
        }
    }

    /** Habla y espera a terminar. */
    suspend fun say(text: String) {
        if (text.isBlank()) return
        if (withTimeoutOrNull(5_000) { ready.await() } != true) return
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        waiting[id] = done
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        withTimeoutOrNull(60_000L + text.length * 120L) { done.await() }
    }

    fun stop() { tts?.stop(); waiting.values.forEach { it.complete(Unit) }; waiting.clear() }
}
