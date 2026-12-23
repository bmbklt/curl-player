package app.mpvnova.player.lingo.subtitle

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.lingo.PlaybackDebugLog

/**
 * Subtitles of the current episode when another app hands over a whole series.
 *
 * LampaX (and DDD player's other launchers) send a series as a playlist: `video_list`
 * (episode links), `video_list.name`, and `video_list.subtitles`, one Bundle per episode
 * with `uris` and `names`. Plain `subs` / `subs.name` come only with single videos.
 * mpvNova reads only `subs`, so for series the subtitles were lost; this copies the
 * playing episode's ones into `subs` / `subs.name` before anything else reads the intent.
 */
internal object PlaylistSubtitles {
    private const val TAG = "LingoLaunch"
    private const val VIDEO_LIST = "video_list"
    private const val VIDEO_LIST_SUBTITLES = "video_list.subtitles"

    fun addCurrentEpisodeSubtitles(intent: Intent) {
        if (BuildConfig.DEBUG) PlaybackDebugLog.launch(intent) // what the other app sent, before filtering
        if (intent.hasExtra("subs")) return
        val episode = runCatching { currentEpisodeSubtitles(intent) }.getOrNull() ?: return
        val uris = episode.getParcelableArray("uris")?.filterIsInstance<Uri>().orEmpty()
        if (uris.isEmpty()) return
        intent.putExtra("subs", uris.toTypedArray())
        episode.getStringArray("names")?.takeIf { it.size == uris.size }?.let { intent.putExtra("subs.name", it) }
        if (BuildConfig.DEBUG) Log.d(TAG, "${uris.size} subtitles for the playing episode from $VIDEO_LIST")
    }

    @Suppress("DEPRECATION") // typed getters need API 33
    private fun currentEpisodeSubtitles(intent: Intent): Bundle? {
        val episodes = intent.getParcelableArrayExtra(VIDEO_LIST)?.map { it.toString() }
        val index = episodes?.let { currentIndex(it, intent.dataString) }
        return index?.let { intent.getParcelableArrayListExtra<Bundle>(VIDEO_LIST_SUBTITLES)?.getOrNull(it) }
    }

    /** Position of the playing link in the playlist, or null if it isn't there. */
    fun currentIndex(episodes: List<String>, playing: String?): Int? =
        playing?.let { episodes.indexOf(it) }?.takeIf { it >= 0 }
}
