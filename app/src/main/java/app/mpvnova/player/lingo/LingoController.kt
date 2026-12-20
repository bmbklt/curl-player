package app.mpvnova.player.lingo

import android.util.Log
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.lingo.subtitle.SubtitleLineSource
import app.mpvnova.player.lingo.subtitle.SubtitleSnapshot
import app.mpvnova.player.lingo.subtitle.SubtitleText
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine

/**
 * Entry point of the Lingo features inside the player.
 *
 * Upstream hooks (keep them one line each):
 *  - MPVActivity: `internal val lingo = LingoController()`
 *  - MPVActivityLifecycle.startPlayerForFile: `lingo.onPlayerInitialized()` once libmpv is up
 *  - MPVActivity.onDestroy: `lingo.onDestroy()` before libmpv is destroyed
 */
internal class LingoController {

    val subtitles = SubtitleLineSource(::onSubtitleChanged)

    fun onPlayerInitialized() {
        subtitles.attach()
    }

    fun onDestroy() {
        subtitles.detach()
    }

    private fun onSubtitleChanged(old: SubtitleSnapshot, new: SubtitleSnapshot) {
        if (!BuildConfig.DEBUG) return
        logIfChanged("primary", old.primary, new.primary)
        logIfChanged("secondary", old.secondary, new.secondary)
    }

    // Timing-only updates are skipped: they arrive right after each text change.
    private fun logIfChanged(slot: String, old: SubtitleTrackLine, new: SubtitleTrackLine) {
        if (old.text == new.text && old.language == new.language) return
        val text = if (new.isEmpty) "<none>" else "\"${SubtitleText.singleLine(new.text)}\""
        Log.d(TAG, "$slot [${new.language ?: "?"}] ${new.startSec ?: "-"}..${new.endSec ?: "-"} $text")
    }

    private companion object {
        const val TAG = "Lingo"
    }
}
