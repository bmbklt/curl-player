package app.mpvnova.player.lingo.settings

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.lingo.translate.providers.OfflineTranslation

/**
 * Lingo preferences, kept in their own file ([FILE]) so they never mix with upstream settings.
 * Edited in Settings → Language learning (LingoPreferenceFragment, res/xml/pref_lingo.xml);
 * the keys below must match that XML.
 */
class LingoSettings(context: Context) {
    private val isTv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Long-press OK in the player opens word mode. Off: OK behaves exactly as upstream. */
    val enabled: Boolean get() = prefs.getBoolean(KEY_ENABLED, true)

    /** Language translations are shown in (ISO 639-1). */
    val targetLanguage: String get() = string(KEY_TARGET_LANGUAGE) ?: DEFAULT_TARGET_LANGUAGE

    /** Used when a subtitle track has no language tag and the title gives no hint. */
    val fallbackSourceLanguage: String get() = string(KEY_FALLBACK_SOURCE) ?: DEFAULT_SOURCE_LANGUAGE

    /** Translate the whole subtitle line together with the word. */
    val translateLine: Boolean get() = prefs.getBoolean(KEY_TRANSLATE_LINE, true)

    /** Pronunciation in the learner's alphabet where a transcriber exists ("hello" [хэло́у]). */
    val nativeTranscription: Boolean get() = prefs.getBoolean(KEY_NATIVE_TRANSCRIPTION, true)

    /** Translate on the device when online translation fails; only in builds that can. */
    val offlineFallback: Boolean
        get() = OfflineTranslation.IS_AVAILABLE && prefs.getBoolean(KEY_OFFLINE_FALLBACK, true)

    /** Play 4K without the GPU where the GPU is too slow for it (see DirectVideo). */
    val directVideo: Boolean get() = prefs.getBoolean(KEY_DIRECT_VIDEO, true)

    /** Switch the TV to the frame rate of the video (see RefreshRate). */
    val matchFrameRate: Boolean get() = prefs.getBoolean(KEY_MATCH_FRAME_RATE, true)

    /** Play streams that phones in the home network send (see CastReceiver). */
    val receiveStreams: Boolean get() = prefs.getBoolean(KEY_RECEIVE_STREAMS, isTv)

    /** Add saved words to AnkiDroid. Off: words stay on the device and are sent once it's on again. */
    val ankiEnabled: Boolean get() = prefs.getBoolean(KEY_ANKI_ENABLED, true)

    /** Show the "open AnkiDroid" button in the player bar (only if AnkiDroid is installed). */
    val ankiButton: Boolean get() = prefs.getBoolean(KEY_ANKI_BUTTON, true)

    /** Attach pronunciation recordings to new cards (AnkiDroid and Curl Cards). */
    val ankiAudio: Boolean get() = prefs.getBoolean(KEY_ANKI_AUDIO, true)

    /** Deck for new cards (Anki sub-decks with "::" work too). */
    val ankiDeck: String
        get() = string(KEY_ANKI_DECK)?.trim()?.trim(':')?.takeIf { it.isNotBlank() } ?: DEFAULT_DECK

    /** Curl Cards server used when connecting; the default comes from local.properties. */
    val cardsUrl: String get() = string(KEY_CARDS_URL)?.trim() ?: BuildConfig.CARDS_URL

    /** Ask AnkiDroid to sync with AnkiWeb when leaving the player, if words were added. */
    val ankiSyncOnExit: Boolean get() = prefs.getBoolean(KEY_ANKI_SYNC_ON_EXIT, false)

    /** "Don't add words to Anki" in the AnkiDroid install prompt. */
    fun turnOffAnki() {
        prefs.edit().putBoolean(KEY_ANKI_ENABLED, false).apply()
    }

    private fun string(key: String): String? = prefs.getString(key, null)?.takeIf { it.isNotBlank() }

    companion object {
        const val FILE = "lingo"

        const val KEY_ENABLED = "lingo_enabled"
        const val KEY_TARGET_LANGUAGE = "target_language"
        const val KEY_FALLBACK_SOURCE = "fallback_source_language"
        const val KEY_TRANSLATE_LINE = "translate_line"
        const val KEY_NATIVE_TRANSCRIPTION = "native_transcription"
        const val KEY_OFFLINE_FALLBACK = "offline_fallback"
        const val KEY_DIRECT_VIDEO = "direct_video"
        const val KEY_MATCH_FRAME_RATE = "match_frame_rate"
        const val KEY_RECEIVE_STREAMS = "receive_streams"
        const val KEY_ANKI_ENABLED = "anki_enabled"
        const val KEY_ANKI_BUTTON = "anki_button"
        const val KEY_ANKI_AUDIO = "anki_audio"
        const val KEY_ANKI_DECK = "anki_deck"
        const val KEY_ANKI_SYNC_ON_EXIT = "anki_sync_on_exit"
        const val KEY_CARDS_URL = "cards_url"

        const val DEFAULT_TARGET_LANGUAGE = "ru"
        const val DEFAULT_SOURCE_LANGUAGE = "en"
        const val DEFAULT_DECK = "Колодочка"

        /** Languages offered in the settings lists (ISO 639-1); names come from the system locale. */
        val LANGUAGES = listOf(
            "ru", "en", "uk", "be", "kk", "de", "fr", "es", "it", "pt", "pl", "cs",
            "nl", "sv", "fi", "tr", "el", "he", "ar", "hi", "zh", "ja", "ko",
        )
    }
}
