package app.mpvnova.player.lingo

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.hideControls
import app.mpvnova.player.showControls

/**
 * Taps on the video for phones and tablets (upstream mpvNova is remote-only and ignores
 * touch in the player):
 *  - lower part of the screen, where subtitles are: pause and open word mode at once;
 *  - anywhere else, or when there is no line to pick from: show the player controls;
 *  - with the controls shown, a tap outside them hides them.
 *
 * Buttons, the seek bar and the word picker take their own touches first; only taps that
 * nothing else took reach the listener on the player's full-screen container.
 */
internal class PlayerTouch(
    private val activity: MPVActivity,
    /** Whether a tap on the subtitles may open word mode (word lookup turned on). */
    private val lookupEnabled: () -> Boolean,
    /** Opens word mode; false if there is no subtitle line to pick from. */
    private val openWordMode: () -> Boolean,
) {
    // Lazy: this object is built with the activity, before the activity has a context.
    private val detector by lazy {
        GestureDetector(
            activity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    onTap(e.x, e.y)
                    return true
                }
            },
        )
    }

    @SuppressLint("ClickableViewAccessibility") // performClick runs on every tap
    fun attach() {
        if (!activity.isBindingInitialized) return
        activity.binding.outside.setOnTouchListener { view, event ->
            if (detector.onTouchEvent(event) && event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
            true
        }
    }

    fun detach() {
        if (activity.isBindingInitialized) activity.binding.outside.setOnTouchListener(null)
    }

    private fun onTap(x: Float, y: Float) = with(activity.binding) {
        if (controls.visibility == View.VISIBLE) {
            val onBar = x >= controls.left && x <= controls.right && y >= controls.top && y <= controls.bottom
            if (!onBar) activity.hideControls()
            return@with
        }
        val onSubtitles = y >= outside.height * (1 - SUBTITLE_AREA)
        if (onSubtitles && lookupEnabled() && openWordMode()) return@with
        activity.showControls()
    }

    private companion object {
        /** Share of the screen height, from the bottom, that counts as "on the subtitles". */
        const val SUBTITLE_AREA = 0.4f
    }
}
