package app.mpvnova.player.lingo.youtube

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class WatchedVideo(val video: YouTubeVideo, val positionMs: Long)

/** Past searches and watched videos, newest first. Kept on the device only. */
internal class YouTubeHistory(private val prefs: SharedPreferences) {

    fun searches(): List<String> {
        val saved = array(KEY_SEARCHES)
        return (0 until saved.length()).map(saved::optString).filter(String::isNotEmpty)
    }

    fun addSearch(query: String) =
        saveSearches((listOf(query) + searches().filterNot { it.equals(query, ignoreCase = true) }).take(MAX_SEARCHES))

    fun removeSearch(query: String) = saveSearches(searches() - query)

    fun watched(): List<WatchedVideo> {
        val saved = array(KEY_WATCHED)
        return (0 until saved.length()).mapNotNull { saved.optJSONObject(it) }.mapNotNull(::fromJson)
    }

    /** 0 for videos not started or watched to the end. */
    fun position(id: String): Long = watched().firstOrNull { it.video.id == id }?.positionMs ?: 0

    fun save(video: YouTubeVideo, positionMs: Long) =
        saveWatched((listOf(WatchedVideo(video, positionMs)) + without(video.id)).take(MAX_WATCHED))

    fun removeWatched(id: String) = saveWatched(without(id))

    private fun without(id: String) = watched().filterNot { it.video.id == id }

    private fun saveSearches(searches: List<String>) = prefs.edit {
        putString(KEY_SEARCHES, JSONArray(searches).toString())
    }

    private fun saveWatched(watched: List<WatchedVideo>) = prefs.edit {
        putString(KEY_WATCHED, JSONArray(watched.map(::toJson)).toString())
    }

    private fun array(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, null) ?: "[]")
    } catch (_: JSONException) {
        JSONArray()
    }

    private fun toJson(watched: WatchedVideo) = with(watched.video) {
        JSONObject().put("id", id).put("title", title).put("channel", channel).put("durationSec", durationSec)
            .put("publishedAtMs", publishedAtMs).put("thumbnail", thumbnail).put("positionMs", watched.positionMs)
    }

    private fun fromJson(json: JSONObject): WatchedVideo? {
        val id = json.optString("id").ifEmpty { return null }
        val video = YouTubeVideo(
            id = id,
            title = json.optString("title"),
            channel = json.optString("channel"),
            durationSec = json.optLong("durationSec"),
            publishedAtMs = if (json.has("publishedAtMs")) json.optLong("publishedAtMs") else null,
            thumbnail = json.optString("thumbnail").ifEmpty { null },
        )
        return WatchedVideo(video, json.optLong("positionMs"))
    }

    companion object {
        const val FILE = "lingo_youtube"
        private const val KEY_SEARCHES = "searches"
        private const val KEY_WATCHED = "watched"
        private const val MAX_SEARCHES = 10
        private const val MAX_WATCHED = 50
    }
}
