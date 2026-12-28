package app.mpvnova.player.lingo.youtube

import android.widget.Toast
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.R
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.lingo.subtitle.lingoSubAddCommand
import app.mpvnova.player.mpvCommandFireAndForget
import app.mpvnova.player.removeMpvObserver
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Captions YouTube didn't give at the start: asks again during the video and then shows them. */
internal const val EXTRA_LINGO_LATE_SUBTITLES = "app.mpvnova.player.lingo.LATE_SUBTITLES"

internal class LateSubtitles(private val activity: MPVActivity) : MpvEventObserver {

    private val files by lazy { CaptionFiles.of(activity.applicationContext) }
    private var track: CaptionTrack? = null
    private var worker: ScheduledExecutorService? = null
    private var failures = 0

    fun attach() {
        track = activity.intent.getBundleExtra(EXTRA_LINGO_LATE_SUBTITLES)?.let(CaptionTrack::of) ?: return
        addMpvObserver(this)
    }

    fun detach() {
        if (track == null) return
        track = null
        removeMpvObserver(this)
        worker?.shutdownNow()
        worker = null
    }

    override fun event(eventId: Int) {
        if (eventId == MpvEvent.MPV_EVENT_FILE_LOADED) activity.runOnUiThread(::start)
    }

    private fun start() {
        val wanted = track ?: return
        if (worker != null) return
        worker = Executors.newSingleThreadScheduledExecutor().also { schedule(it, wanted, waitMs = 0) }
    }

    private fun schedule(on: ScheduledExecutorService, wanted: CaptionTrack, waitMs: Long) {
        on.schedule({ load(on, wanted) }, waitMs.coerceAtLeast(SHORTEST_WAIT_MS), TimeUnit.MILLISECONDS)
    }

    private fun load(on: ScheduledExecutorService, wanted: CaptionTrack) {
        val result = files.load(wanted)
        activity.runOnUiThread {
            // The player may have been closed meanwhile.
            if (worker !== on) return@runOnUiThread
            when (result) {
                is SubtitleResult.Ready -> show(result)
                is SubtitleResult.Later -> {
                    if (result.waitMs == 0L) failures++
                    if (failures < MAX_FAILURES) schedule(on, wanted, result.waitMs)
                }
                SubtitleResult.Missing -> Unit
            }
        }
    }

    private fun show(ready: SubtitleResult.Ready) {
        mpvCommandFireAndForget(*lingoSubAddCommand(ready.file.path, "select", ready.name))
        Toast.makeText(activity, R.string.lingo_youtube_subtitles_added, Toast.LENGTH_SHORT).show()
    }

    override fun eventProperty(property: String) = Unit
    override fun eventProperty(property: String, value: Long) = Unit
    override fun eventProperty(property: String, value: String) = Unit
    override fun eventProperty(property: String, value: Double) = Unit
    override fun eventProperty(property: String, value: Boolean) = Unit

    private companion object {
        const val SHORTEST_WAIT_MS = 20_000L

        /** Broken connections and the like; YouTube's limit doesn't count. */
        const val MAX_FAILURES = 5
    }
}
