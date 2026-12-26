package app.mpvnova.player.lingo.video

import android.util.Log
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.mpvSetPropertyString
import kotlin.math.abs
import kotlin.math.roundToInt

/** A display mode of the current resolution. */
internal data class RefreshMode(val id: Int, val rate: Double)

/**
 * Switches the TV to the film's own rhythm. At 60 Hz the frames of a 23.976 fps film stay on
 * screen for two and three refreshes in turn, which makes slow camera moves uneven.
 */
internal class RefreshRate(private val activity: MPVActivity) {

    /** Call on the UI thread. The TV may go black for a moment while it changes mode. */
    fun match(fps: Double) {
        val display = activity.window.decorView.display ?: return
        val current = display.mode
        val modes = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .map { RefreshMode(it.modeId, it.refreshRate.toDouble()) }
        val mode = pick(modes, fps) ?: return
        Log.i(TAG, "refresh rate for $fps fps: ${mode.rate}")
        prefer(mode.id)
        mpvSetPropertyString("display-fps-override", mode.rate.toString())
    }

    /** Back to the system's own choice. Call on the UI thread. */
    fun reset() {
        if (activity.window.attributes.preferredDisplayModeId == SYSTEM_CHOICE) return
        prefer(SYSTEM_CHOICE)
        val display = activity.window.decorView.display ?: return
        val default = display.supportedModes.maxOf { it.refreshRate }
        mpvSetPropertyString("display-fps-override", default.toString())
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

        /** Tells 23.976 from 24 (0.1 % apart), yet allows for rounded frame rates in files. */
        private const val TOLERANCE = 0.0004

        /** The fastest mode that shows every frame equally long; null if there is none. */
        fun pick(modes: List<RefreshMode>, fps: Double): RefreshMode? {
            if (!fps.isFinite() || fps <= 0.0) return null
            return modes.filter { mode ->
                val refreshes = (mode.rate / fps).roundToInt()
                refreshes >= 1 && abs(mode.rate / (refreshes * fps) - 1) <= TOLERANCE
            }.maxByOrNull { it.rate }
        }
    }
}
