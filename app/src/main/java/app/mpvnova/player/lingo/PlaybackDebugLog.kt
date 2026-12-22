package app.mpvnova.player.lingo

import android.content.Intent
import android.os.Bundle
import android.util.Log
import app.mpvnova.player.mpvGetPropertyString
import org.json.JSONArray

/**
 * Debug builds only: logs what the launching app handed over (the intent and its extras)
 * and which subtitle tracks mpv ended up with. Helps with apps like LampaX whose subtitles
 * arrive as links with odd names. Read with `adb logcat -s LingoLaunch`.
 */
internal object PlaybackDebugLog {
    private const val TAG = "LingoLaunch"
    private const val MAX_VALUE = 400

    fun launch(intent: Intent?) {
        intent ?: return
        Log.d(TAG, "intent action=${intent.action} type=${intent.type} data=${intent.dataString?.take(MAX_VALUE)}")
        intent.extras?.let(::extras)
    }

    @Suppress("DEPRECATION") // Bundle.get: we want every value, whatever its type
    private fun extras(bundle: Bundle) {
        for (key in bundle.keySet().sorted()) {
            val value = runCatching { bundle.get(key) }.getOrNull()
            val text = when (value) {
                is Array<*> -> value.joinToString(prefix = "[", postfix = "]") { it.toString() }
                is IntArray -> value.contentToString()
                is LongArray -> value.contentToString()
                is BooleanArray -> value.contentToString()
                is Bundle -> value.keySet().joinToString(prefix = "{", postfix = "}")
                else -> value.toString()
            }
            Log.d(TAG, "extra $key = ${text.take(MAX_VALUE)}")
        }
    }

    /** Subtitle tracks as mpv sees them: id, selection, codec, language, title, file. */
    fun tracks() {
        val json = mpvGetPropertyString("track-list") ?: return
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return
        val subtitleTracks = (0 until list.length()).mapNotNull(list::optJSONObject)
            .filter { it.optString("type") == "sub" }
        for (track in subtitleTracks) {
            Log.d(
                TAG,
                "sub #${track.optInt("id")} selected=${track.optBoolean("selected")} " +
                    "external=${track.optBoolean("external")} codec=${track.optString("codec")} " +
                    "lang=${track.optString("lang")} title=\"${track.optString("title")}\" " +
                    "file=${track.optString("external-filename").take(MAX_VALUE)}",
            )
        }
        Log.d(TAG, "subtitle tracks: ${subtitleTracks.size}; sid=${mpvGetPropertyString("sid")} " +
            "secondary-sid=${mpvGetPropertyString("secondary-sid")}")
    }
}
