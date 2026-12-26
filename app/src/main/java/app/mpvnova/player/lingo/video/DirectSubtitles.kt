package app.mpvnova.player.lingo.video

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.mpvnova.player.lingo.subtitle.SubtitleSnapshot
import app.mpvnova.player.mpvGetPropertyDouble
import app.mpvnova.player.mpvGetPropertyString

/** The user's subtitle look, in mpv's units: pixels on a 720 px high screen. */
internal data class DirectSubtitleStyle(
    val fontSize: Double,
    val marginY: Double,
    /** 100 is the bottom of the screen, 0 the top. */
    val position: Double,
    /** The same for the second subtitle, 0 (the top) unless the user moved it. */
    val secondaryPosition: Double,
    val color: Int,
    val bold: Boolean,
) {
    companion object {
        private const val DEFAULT_FONT_SIZE = 38.0
        private const val DEFAULT_MARGIN_Y = 34.0
        private const val BOTTOM = 100.0

        fun read() = DirectSubtitleStyle(
            fontSize = (mpvGetPropertyDouble("sub-font-size") ?: DEFAULT_FONT_SIZE) *
                (mpvGetPropertyDouble("sub-scale") ?: 1.0),
            marginY = mpvGetPropertyDouble("sub-margin-y") ?: DEFAULT_MARGIN_Y,
            position = (mpvGetPropertyDouble("sub-pos") ?: BOTTOM).coerceIn(0.0, BOTTOM),
            secondaryPosition = (mpvGetPropertyDouble("secondary-sub-pos") ?: 0.0).coerceIn(0.0, BOTTOM),
            color = runCatching { Color.parseColor(mpvGetPropertyString("sub-color")) }.getOrDefault(Color.WHITE),
            bold = mpvGetPropertyString("sub-bold") == "yes",
        )
    }
}

/**
 * Subtitles drawn by the app: mpv can't draw over video that goes straight to the screen.
 * Plain text in the user's size, colour and position; ASS styling and picture subtitles are lost.
 */
internal class DirectSubtitles(context: Context) {
    private val primary = OutlinedText(context)
    private val secondary = OutlinedText(context)

    private val root = FrameLayout(context).apply {
        isFocusable = false
        isClickable = false
        addView(primary.view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        addView(secondary.view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
    }

    /** Puts the subtitles right above the video, below every control of the player. */
    fun attach(video: View) {
        val container = video.parent as? ViewGroup ?: return
        if (root.parent === container) return
        detach()
        container.addView(root, container.indexOfChild(video) + 1, ViewGroup.LayoutParams(MATCH, MATCH))
    }

    fun detach() {
        (root.parent as? ViewGroup)?.removeView(root)
    }

    fun show(snapshot: SubtitleSnapshot, style: DirectSubtitleStyle, showPrimary: Boolean, showSecondary: Boolean) {
        val height = (root.parent as? View)?.height ?: return
        val unit = height / MPV_SCREEN_HEIGHT
        primary.show(if (showPrimary) snapshot.primary.text else "", style, unit)
        secondary.show(if (showSecondary) snapshot.secondary.text else "", style, unit)
        val margin = (style.marginY * unit).toInt()
        place(primary.view, style.position, height, margin)
        place(secondary.view, style.secondaryPosition, height, margin)
    }

    /** In the lower half text grows upwards from its position, in the upper half downwards. */
    private fun place(view: View, position: Double, height: Int, margin: Int) {
        val fromBottom = position >= FULL_PERCENT / 2
        val offset = height * (if (fromBottom) FULL_PERCENT - position else position) / FULL_PERCENT
        val params = view.layoutParams as FrameLayout.LayoutParams
        params.gravity = if (fromBottom) Gravity.BOTTOM else Gravity.TOP
        params.setMargins(margin, 0, margin, 0)
        if (fromBottom) params.bottomMargin = margin + offset.toInt() else params.topMargin = margin + offset.toInt()
        view.layoutParams = params
    }

    /** Text with a black outline: a stroked copy under the filled one. */
    private class OutlinedText(context: Context) {
        private val outline = text(context).apply {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            setTextColor(Color.BLACK)
        }
        private val fill = text(context)

        val view = FrameLayout(context).apply {
            addView(outline, FrameLayout.LayoutParams(MATCH, WRAP))
            addView(fill, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        fun show(text: String, style: DirectSubtitleStyle, unit: Double) {
            view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            if (text.isEmpty()) return
            val size = (style.fontSize * unit).toFloat()
            for (layer in listOf(outline, fill)) {
                layer.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                layer.typeface = if (style.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                layer.text = text
            }
            outline.paint.strokeWidth = size * OUTLINE_SHARE
            fill.setTextColor(style.color)
        }

        private fun text(context: Context) = TextView(context).apply { gravity = Gravity.CENTER_HORIZONTAL }
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val MPV_SCREEN_HEIGHT = 720.0
        const val FULL_PERCENT = 100.0
        const val OUTLINE_SHARE = 0.12f
    }
}
