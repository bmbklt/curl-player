package app.mpvnova.player.lingo

import android.util.Log
import android.view.KeyEvent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.R
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.lingo.subtitle.SubtitleLineSource
import app.mpvnova.player.lingo.subtitle.SubtitleSnapshot
import app.mpvnova.player.lingo.subtitle.SubtitleText
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.text.BreakIteratorTokenizer
import app.mpvnova.player.removeMpvObserver
import app.mpvnova.player.showToast

/**
 * Entry point of the Lingo features inside the player.
 *
 * Upstream hooks (keep them one line each):
 *  - MPVActivity: `internal val lingo = LingoController(this)`
 *  - MPVActivity.dispatchKeyEvent: `lingo.handleKey(ev)` before mpvNova's own key handling
 *  - MPVActivityLifecycle.startPlayerForFile: `lingo.onPlayerInitialized()` once libmpv is up
 *  - MPVActivity.onDestroy: `lingo.onDestroy()` before libmpv is destroyed
 */
internal class LingoController(private val activity: MPVActivity) {

    val subtitles = SubtitleLineSource(::onSubtitleChanged)

    private val wordMode = WordMode(activity, subtitles, BreakIteratorTokenizer(), ::onWordSelected)

    private val playerEvents = object : MpvEventObserver {
        override fun eventProperty(property: String) = Unit
        override fun eventProperty(property: String, value: Long) = Unit
        override fun eventProperty(property: String, value: String) = Unit
        override fun eventProperty(property: String, value: Double) = Unit
        override fun eventProperty(property: String, value: Boolean) {
            if (property == "pause") wordMode.onPauseChanged(value)
        }
        override fun event(eventId: Int) {
            // A new file replaces the line being picked from.
            if (eventId == MpvEvent.MPV_EVENT_START_FILE) activity.runOnUiThread { wordMode.cancel() }
        }
    }

    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) = wordMode.cancel()
    }

    private var initialized = false

    fun onPlayerInitialized() {
        if (initialized) return
        initialized = true
        subtitles.attach()
        addMpvObserver(playerEvents)
        activity.lifecycle.addObserver(lifecycleObserver)
    }

    fun onDestroy() {
        wordMode.cancel()
        if (!initialized) return
        initialized = false
        activity.lifecycle.removeObserver(lifecycleObserver)
        removeMpvObserver(playerEvents)
        subtitles.detach()
    }

    /** Returns true if Lingo consumed the key. Must run before mpvNova's own key handling. */
    fun handleKey(ev: KeyEvent): Boolean = initialized && wordMode.handleKey(ev)

    // Phase 3 replaces this with the translation panel.
    private fun onWordSelected(text: String, line: SubtitleTrackLine) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "selected [${line.language}] \"$text\" in \"${SubtitleText.singleLine(line.text)}\"")
        }
        activity.showToast(activity.getString(R.string.lingo_selected_placeholder, text))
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
