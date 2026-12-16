package app.linguo

import android.content.Context
import android.speech.tts.TextToSpeech
import app.linguo.core.Lang
import java.util.Locale

/** Offline pronunciation through Android's text-to-speech (PRD L8). Starts lazily. */
class Speaker(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, Lang>? = null

    fun speak(text: String, lang: Lang) {
        val t = tts
        if (t == null) {
            pending = text to lang
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                pending?.let { (s, l) -> if (ready) say(s, l) }
                pending = null
            }
            return
        }
        if (ready) say(text, lang) else pending = text to lang
    }

    private fun say(text: String, lang: Lang) {
        val t = tts ?: return
        t.language = if (lang == Lang.EN) Locale.UK else Locale.GERMANY
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "linguo")
    }
}
