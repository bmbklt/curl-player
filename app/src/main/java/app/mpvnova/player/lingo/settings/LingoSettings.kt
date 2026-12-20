package app.mpvnova.player.lingo.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * Lingo preferences, kept in their own file so they never mix with upstream settings.
 * There is no settings screen yet (phase 5); the defaults are English subtitles -> Russian.
 */
class LingoSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Language translations are shown in (ISO 639-1). */
    val targetLanguage: String
        get() = prefs.getString(KEY_TARGET_LANGUAGE, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_TARGET_LANGUAGE

    /** Used when a subtitle track has no language tag and the title gives no hint. */
    val fallbackSourceLanguage: String
        get() = prefs.getString(KEY_FALLBACK_SOURCE, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SOURCE_LANGUAGE

    private companion object {
        const val FILE = "lingo"
        const val KEY_TARGET_LANGUAGE = "target_language"
        const val KEY_FALLBACK_SOURCE = "fallback_source_language"
        const val DEFAULT_TARGET_LANGUAGE = "ru"
        const val DEFAULT_SOURCE_LANGUAGE = "en"
    }
}
