package app.mpvnova.player.lingo.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Says a word or phrase aloud in the subtitle's language.
 *
 * Uses the device's text-to-speech engine (Google's on most phones, tablets and TV boxes),
 * which works offline once the voice is installed. When the engine has no voice for the
 * language, it plays Google Translate's online voice instead. Call on the main thread.
 */
class Pronouncer(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, String?>? = null
    private var player: MediaPlayer? = null

    fun speak(text: String, language: String?) {
        val phrase = text.trim()
        if (phrase.isEmpty()) return
        stopOnline()
        val engine = tts
        if (engine == null) {
            pending = phrase to language
            tts = TextToSpeech(context.applicationContext, ::onInit)
            return
        }
        if (!ready) {
            pending = phrase to language
            return
        }
        speakWith(engine, phrase, language)
    }

    fun shutdown() {
        stopOnline()
        tts?.shutdown()
        tts = null
        ready = false
        pending = null
    }

    private fun onInit(status: Int) {
        val engine = tts ?: return
        ready = status == TextToSpeech.SUCCESS
        val (text, language) = pending ?: return
        pending = null
        if (ready) speakWith(engine, text, language) else playOnline(text, language)
    }

    private fun speakWith(engine: TextToSpeech, text: String, language: String?) {
        val locale = language?.let(Locale::forLanguageTag) ?: Locale.ENGLISH
        val available = engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE
        if (!available || engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            playOnline(text, language)
            return
        }
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID) != TextToSpeech.SUCCESS) {
            playOnline(text, language)
        }
    }

    /** Google Translate's voice: needs internet, covers the languages Translate speaks. */
    private fun playOnline(text: String, language: String?) {
        val url = Uri.parse(ONLINE_TTS).buildUpon()
            .appendQueryParameter("ie", "UTF-8")
            .appendQueryParameter("client", "tw-ob")
            .appendQueryParameter("tl", language ?: "en")
            .appendQueryParameter("q", text.take(MAX_ONLINE_CHARS))
            .build()
        val media = MediaPlayer()
        player = media
        runCatching {
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            media.setDataSource(context, url, mapOf("User-Agent" to USER_AGENT))
            media.setOnPreparedListener { it.start() }
            media.setOnCompletionListener { stopOnline() }
            media.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "online voice failed: $what/$extra")
                stopOnline()
                true
            }
            media.prepareAsync()
        }.onFailure {
            Log.w(TAG, "online voice failed: ${it.message}")
            stopOnline()
        }
    }

    private fun stopOnline() {
        player?.let { runCatching { it.release() } }
        player = null
    }

    private companion object {
        const val TAG = "Lingo"
        const val UTTERANCE_ID = "lingo-word"
        const val ONLINE_TTS = "https://translate.google.com/translate_tts"
        const val USER_AGENT = "Mozilla/5.0"

        /** Google's online voice takes about 200 characters per request. */
        const val MAX_ONLINE_CHARS = 200
    }
}
