package app.mpvnova.player.lingo.video

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.mpvGetPropertyBoolean
import app.mpvnova.player.mpvGetPropertyDouble
import app.mpvnova.player.mpvSetPropertyString
import app.mpvnova.player.removeMpvObserver
import kotlin.math.abs
import kotlin.math.roundToInt

/** A display mode of the current resolution. */
internal data class RefreshMode(val id: Int, val rate: Double)

/**
 * Switches the TV to the video's own rhythm. At 60 Hz the frames of a 24 or 25 fps film stay on
 * screen for two and three refreshes in turn, which makes slow camera moves uneven.
 *
 * TVs only: the switch may turn the picture black for a moment, and phones manage their screen
 * themselves. Android undoes it when the player is left, as the mode belongs to its window.
 */
internal class RefreshRate(
    private val activity: MPVActivity,
    private val enabled: () -> Boolean,
) : MpvEventObserver {

    private val handler = Handler(Looper.getMainLooper())
    private val measure = Runnable { match(mpvGetPropertyDouble("estimated-vf-fps")) }

    fun attach() {
        val uiMode = activity.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        if (uiMode.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) addMpvObserver(this)
    }

    fun detach() {
        removeMpvObserver(this)
        handler.removeCallbacks(measure)
    }

    override fun event(eventId: Int) {
        if (eventId != MpvEvent.MPV_EVENT_FILE_LOADED) return
        val isVideo = mpvGetPropertyBoolean("current-tracks/video/image") == false
        val fps = mpvGetPropertyDouble("container-fps")
        activity.runOnUiThread {
            handler.removeCallbacks(measure)
            when {
                !isVideo || !enabled() -> prefer(SYSTEM_CHOICE)
                standardRate(fps) != null -> match(fps)
                // Some streams don't say: see how far apart their frames are once they play.
                else -> handler.postDelayed(measure, MEASURE_AFTER_MS)
            }
        }
    }

    override fun eventProperty(property: String) = Unit
    override fun eventProperty(property: String, value: Long) = Unit
    override fun eventProperty(property: String, value: Double) = Unit
    override fun eventProperty(property: String, value: Boolean) = Unit
    override fun eventProperty(property: String, value: String) = Unit

    private fun match(reportedFps: Double?) {
        val display = activity.window.decorView.display ?: return
        val current = display.mode
        val modes = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .map { RefreshMode(it.modeId, it.refreshRate.toDouble()) }
        val mode = standardRate(reportedFps)?.let { pick(modes, it) }
        Log.i(TAG, "refresh rate for $reportedFps fps: ${mode?.rate ?: "unchanged"}")
        prefer(mode?.id ?: SYSTEM_CHOICE)
        if (mode != null) mpvSetPropertyString("display-fps-override", mode.rate.toString())
    }

    private fun prefer(modeId: Int) {
        val attributes = activity.window.attributes
        if (attributes.preferredDisplayModeId == modeId) return
        attributes.preferredDisplayModeId = modeId
        activity.window.attributes = attributes
    }

    companion object {
        private const val TAG = "Lingo"
        private const val SYSTEM_CHOICE = 0
        private const val MEASURE_AFTER_MS = 4_000L
        private const val NTSC = 1000.0 / 1001

        private val STANDARD_RATES =
            listOf(24 * NTSC, 24.0, 25.0, 30 * NTSC, 30.0, 48.0, 50.0, 60 * NTSC, 60.0)

        /** Files round their rate and streams give an average: 0.5 % off still means the standard one. */
        private const val ROUNDING = 0.005

        /** Tells 23.976 from 24 (0.1 % apart). */
        private const val TOLERANCE = 0.0004

        /** The real frame rate behind a reported one; null if it is missing or makes no sense. */
        fun standardRate(fps: Double?): Double? =
            STANDARD_RATES.minByOrNull { abs(it - (fps ?: 0.0)) }?.takeIf { abs((fps ?: 0.0) / it - 1) <= ROUNDING }

        /**
         * The slowest mode that shows every frame equally long; null if there is none. One refresh
         * per frame is best: with two (25 fps at 50 Hz) a frame that is a moment late or early
         * lands on the wrong one, and frames stay for 20 and 60 ms in turn instead of 40.
         */
        fun pick(modes: List<RefreshMode>, fps: Double): RefreshMode? = modes.filter { mode ->
            val refreshes = (mode.rate / fps).roundToInt()
            refreshes >= 1 && abs(mode.rate / (refreshes * fps) - 1) <= TOLERANCE
        }.minByOrNull { it.rate }
    }
}
