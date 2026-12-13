package com.vivid.app.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Lectura en voz alta con el motor TTS del sistema (sin dependencias ni
 * red). Singleton perezoso: la primera llamada crea el motor y encola el
 * texto hasta que termina de inicializar.
 */
object TextSpeaker {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    fun speak(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val engine = ensure(context)
        if (ready) {
            engine?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "vivid-tts")
        } else {
            pending = clean
        }
    }

    fun isSpeaking(): Boolean = tts?.isSpeaking == true

    fun stop() {
        tts?.stop()
    }

    private fun ensure(context: Context): TextToSpeech? {
        if (tts == null) {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    tts?.language = Locale.getDefault()
                    pending?.let { text ->
                        pending = null
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vivid-tts")
                    }
                }
            }
        }
        return tts
    }
}
