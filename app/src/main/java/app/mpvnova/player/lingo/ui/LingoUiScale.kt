package app.mpvnova.player.lingo.ui

import android.content.Context

/** Text and spacing factor for the Lingo overlay: sized for a TV, smaller on phones. */
internal object LingoUiScale {
    /** A 1080p TV is 540 dp tall; phones in landscape are about 360–420 dp. */
    private const val TV_HEIGHT_DP = 540f
    private const val MIN = 0.65f

    fun of(context: Context): Float =
        (context.resources.configuration.smallestScreenWidthDp / TV_HEIGHT_DP).coerceIn(MIN, 1f)
}
