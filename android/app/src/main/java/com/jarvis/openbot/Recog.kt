package com.jarvis.openbot

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * Reconocedor para las preguntas. En Samsung el reconocedor por defecto puede ser el de Samsung,
 * que entiende mal nombres en inglés ("chatgpt" -> "chaylili"); preferimos el de Google si está.
 */
object Recog {
    private val BIAS = arrayListOf(
        "ChatGPT", "Claude", "OpenBot", "WhatsApp", "YouTube", "Gmail", "Google", "Instagram", "TikTok",
        "Spotify", "Facebook", "Telegram", "Netflix", "Chrome", "Maps", "Jarvis",
    )

    fun create(ctx: Context): SpeechRecognizer {
        val services = ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val google = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google.") }
        return if (google != null)
            SpeechRecognizer.createSpeechRecognizer(ctx, ComponentName(google.serviceInfo.packageName, google.serviceInfo.name))
        else SpeechRecognizer.createSpeechRecognizer(ctx)
    }

    fun intent(ctx: Context): Intent {
        val lang = if (Locale.getDefault().language == "es") Locale.getDefault().toLanguageTag() else "es-ES"
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            // Corta antes cuando dejas de hablar
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
            if (Build.VERSION.SDK_INT >= 33) {
                val bias = ArrayList(BIAS)
                Prefs.agents(ctx).forEach { bias += it }
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, bias)
            }
        }
    }
}
