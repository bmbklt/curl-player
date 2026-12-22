package app.mpvnova.player.lingo

import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.R
import app.mpvnova.player.hideControls
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.touch.LineSkip
import app.mpvnova.player.lingo.touch.SkipAction
import app.mpvnova.player.lingo.touch.SkipDirection
import app.mpvnova.player.lingo.ui.LingoUiScale
import app.mpvnova.player.mpvCommandFireAndForget
import app.mpvnova.player.mpvGetPropertyString
import app.mpvnova.player.refreshVisibleControlsTimeout
import app.mpvnova.player.showControls
import app.mpvnova.player.togglePauseFromUser

/**
 * Touch on the video for phones and tablets (upstream mpvNova is remote-only and ignores
 * touch in the player):
 *  - tap on the lower part of the screen, where subtitles are: pause and open word mode;
 *  - tap anywhere else: show or hide the player controls, with a big play/pause button
 *    in the middle;
 *  - double tap on the left / right third: previous / next subtitle line (10 s without
 *    subtitles), see [LineSkip]; more taps on the same side keep stepping, as in YouTube;
 *  - double tap in the middle: play/pause.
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
    /** The primary subtitle line on screen now (for "replay this line"). */
    private val currentLine: () -> SubtitleTrackLine,
) {
    private enum class Zone { LEFT, MIDDLE, RIGHT }

    /** Set when a tap already did something, so the delayed single-tap action is skipped. */
    private var tapHandled = false
    private var streakSide: Zone? = null
    private var streakAt = 0L

    private var centreButton: ImageButton? = null
    private var skipIndicator: TextView? = null
    private var shownPauseIcon: Boolean? = null

    // Keeps the centre button in step with the player bar: shown, faded and hidden with it.
    private val followControls = ViewTreeObserver.OnPreDrawListener {
        syncCentreButton()
        true
    }

    // Lazy: this object is built with the activity, before the activity has a context.
    private val detector by lazy {
        GestureDetector(
            activity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    tapHandled = onTapUp(e.x, e.y)
                    return true
                }

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!tapHandled) toggleControls(e.x, e.y)
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    tapHandled = true
                    onDoubleTapAt(e.x, e.y)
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
        // TV boxes have no touchscreen: no centre button there.
        if (activity.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
            addCentreButton()
            addSkipIndicator()
            activity.binding.outside.viewTreeObserver.addOnPreDrawListener(followControls)
        }
    }

    fun detach() {
        if (!activity.isBindingInitialized) return
        val outside = activity.binding.outside
        outside.setOnTouchListener(null)
        outside.viewTreeObserver.removeOnPreDrawListener(followControls)
        centreButton?.let(outside::removeView)
        skipIndicator?.let(outside::removeView)
        centreButton = null
        skipIndicator = null
    }

    /** Immediate part of a tap. True if it did something (the delayed part then does nothing). */
    private fun onTapUp(x: Float, y: Float): Boolean {
        val zone = zoneAt(x)
        if (zone != Zone.MIDDLE && zone == streakSide && SystemClock.uptimeMillis() - streakAt < STREAK_MS) {
            skip(zone)
            return true
        }
        if (controlsVisible()) return false
        val onSubtitles = y >= activity.binding.outside.height * (1 - SUBTITLE_AREA)
        return onSubtitles && lookupEnabled() && openWordMode()
    }

    private fun toggleControls(x: Float, y: Float) {
        if (!controlsVisible()) {
            activity.showControls()
        } else if (!isOnControls(x, y)) {
            activity.hideControls()
        }
    }

    private fun onDoubleTapAt(x: Float, y: Float) {
        if (isOnControls(x, y)) return
        when (val zone = zoneAt(x)) {
            Zone.MIDDLE -> {
                streakSide = null
                activity.togglePauseFromUser()
            }
            else -> skip(zone)
        }
    }

    private fun skip(zone: Zone) {
        val direction = if (zone == Zone.LEFT) SkipDirection.BACK else SkipDirection.FORWARD
        val now = SystemClock.uptimeMillis()
        val continuing = streakSide == zone && now - streakAt < STREAK_MS
        val action = LineSkip.decide(
            direction = direction,
            positionSec = activity.psc.position.takeIf { it >= 0 }?.let { it / MILLIS_PER_SECOND },
            line = currentLine(),
            hasSubtitles = mpvGetPropertyString("sid").let { it != null && it != "no" },
            continuingBack = continuing && direction == SkipDirection.BACK,
        )
        when (action) {
            is SkipAction.SubSeek -> mpvCommandFireAndForget("sub-seek", action.lines.toString())
            is SkipAction.Seek -> mpvCommandFireAndForget("seek", action.seconds.toString(), "relative+exact")
        }
        streakSide = zone
        streakAt = now
        showSkipIndicator(zone, action)
        if (controlsVisible()) activity.refreshVisibleControlsTimeout()
    }

    private fun zoneAt(x: Float): Zone {
        val width = activity.binding.outside.width.takeIf { it > 0 } ?: return Zone.MIDDLE
        return when {
            x < width * SIDE_SHARE -> Zone.LEFT
            x > width * (1 - SIDE_SHARE) -> Zone.RIGHT
            else -> Zone.MIDDLE
        }
    }

    private fun controlsVisible(): Boolean = activity.binding.controls.visibility == View.VISIBLE

    private fun isOnControls(x: Float, y: Float): Boolean = with(activity.binding.controls) {
        visibility == View.VISIBLE && x >= left && x <= right && y >= top && y <= bottom
    }

    private fun addCentreButton() {
        val size = dp(CENTRE_BUTTON_DP)
        val button = ImageButton(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(SCRIM_COLOR)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            val padding = size / CENTRE_ICON_PADDING_DIVISOR
            setPadding(padding, padding, padding, padding)
            setColorFilter(Color.WHITE)
            contentDescription = activity.getString(R.string.lingo_touch_play_pause)
            isFocusable = false // the remote keeps using the player bar
            visibility = View.GONE
            setOnClickListener {
                activity.togglePauseFromUser()
                activity.refreshVisibleControlsTimeout()
            }
        }
        val params = RelativeLayout.LayoutParams(size, size).apply { addRule(RelativeLayout.CENTER_IN_PARENT) }
        activity.binding.outside.addView(button, params)
        centreButton = button
        shownPauseIcon = null
    }

    private fun addSkipIndicator() {
        val view = TextView(activity).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, INDICATOR_TEXT_SP * LingoUiScale.of(activity))
            val padding = dp(INDICATOR_PADDING_DP)
            setPadding(padding, padding, padding, padding)
            background = GradientDrawable().apply {
                cornerRadius = dp(INDICATOR_RADIUS_DP).toFloat()
                setColor(SCRIM_COLOR)
            }
            visibility = View.GONE
        }
        val params = RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.WRAP_CONTENT,
            RelativeLayout.LayoutParams.WRAP_CONTENT,
        ).apply { addRule(RelativeLayout.CENTER_VERTICAL) }
        activity.binding.outside.addView(view, params)
        skipIndicator = view
    }

    private fun showSkipIndicator(zone: Zone, action: SkipAction) {
        val view = skipIndicator ?: return
        val text = when (action) {
            is SkipAction.SubSeek -> when {
                action.lines > 0 -> R.string.lingo_touch_next_line
                action.lines == 0 -> R.string.lingo_touch_line_start
                else -> R.string.lingo_touch_previous_line
            }
            is SkipAction.Seek ->
                if (action.seconds < 0) R.string.lingo_touch_seek_back else R.string.lingo_touch_seek_forward
        }
        view.setText(text)
        val params = view.layoutParams as RelativeLayout.LayoutParams
        params.removeRule(RelativeLayout.ALIGN_PARENT_START)
        params.removeRule(RelativeLayout.ALIGN_PARENT_END)
        params.addRule(if (zone == Zone.LEFT) RelativeLayout.ALIGN_PARENT_START else RelativeLayout.ALIGN_PARENT_END)
        params.marginStart = dp(INDICATOR_EDGE_DP)
        params.marginEnd = dp(INDICATOR_EDGE_DP)
        view.layoutParams = params
        view.animate().cancel()
        view.alpha = 1f
        view.visibility = View.VISIBLE
        view.animate().alpha(0f).setStartDelay(INDICATOR_SHOW_MS).setDuration(INDICATOR_FADE_MS)
            .withEndAction { view.visibility = View.GONE }
            .start()
    }

    private fun syncCentreButton() {
        val button = centreButton ?: return
        val controls = activity.binding.controls
        if (button.visibility != controls.visibility) button.visibility = controls.visibility
        if (button.alpha != controls.alpha) button.alpha = controls.alpha
        val paused = activity.psc.pause
        if (shownPauseIcon != paused) {
            shownPauseIcon = paused
            button.setImageResource(if (paused) R.drawable.ic_play_arrow_black_24dp else R.drawable.ic_pause_black_24dp)
        }
    }

    private fun dp(value: Float): Int =
        (value * activity.resources.displayMetrics.density * LingoUiScale.of(activity)).toInt()

    private companion object {
        /** Share of the screen height, from the bottom, that counts as "on the subtitles". */
        const val SUBTITLE_AREA = 0.4f

        /** Share of the width on each side for double-tap skipping. */
        const val SIDE_SHARE = 1f / 3

        /** After a double tap, single taps on the same side within this time keep skipping. */
        const val STREAK_MS = 800L

        const val MILLIS_PER_SECOND = 1000.0
        const val SCRIM_COLOR = 0x8C000000.toInt()
        const val CENTRE_BUTTON_DP = 80f
        const val CENTRE_ICON_PADDING_DIVISOR = 5
        const val INDICATOR_TEXT_SP = 22f
        const val INDICATOR_PADDING_DP = 16f
        const val INDICATOR_RADIUS_DP = 20f
        const val INDICATOR_EDGE_DP = 48f
        const val INDICATOR_SHOW_MS = 450L
        const val INDICATOR_FADE_MS = 250L
    }
}
