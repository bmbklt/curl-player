package app.mpvnova.player.lingo.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.mpvnova.player.R

/**
 * The subtitle line drawn as text with the selected word highlighted, shown in place of
 * mpv's own primary subtitle while word mode is open. Built in code so the fork adds no
 * layout files that could collide with upstream resources.
 *
 * With touch, a finger on the line picks words ([TouchListener.onWordsTouched]) and a tap
 * anywhere outside the panels is [TouchListener.onOutsideTap].
 */
class WordPickerOverlay(private val context: Context) {

    interface TouchListener {
        /** Words [from]..[to] (see [WordSelection.wordAt]) are under the finger; [done] on release. */
        fun onWordsTouched(from: Int, to: Int, done: Boolean)

        fun onOutsideTap()
    }

    var touchListener: TouchListener? = null

    private val scale = LingoUiScale.of(context)

    private val lineView = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LINE_TEXT_SP * scale)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setShadowLayer(dp(2f), 0f, dp(1f), Color.BLACK)
        setLineSpacing(dp(4f), 1f)
    }

    private val hintView = TextView(context).apply {
        setTextColor(HINT_COLOR)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_TEXT_SP * scale)
        gravity = Gravity.CENTER
        setText(R.string.lingo_picker_hint)
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val padH = dp(PANEL_PADDING_H_DP).toInt()
        val padV = dp(PANEL_PADDING_V_DP).toInt()
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            setColor(PANEL_COLOR)
            cornerRadius = dp(PANEL_CORNER_DP)
        }
        addView(lineView, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(hintView, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(HINT_GAP_DP).toInt() })
        // A tap on the panel around the words must not count as a tap on the video.
        isClickable = true
    }

    /** Translation of the selection, shown above the line once the user presses OK. */
    val translation = TranslationPanel(context).apply { view.isClickable = true }

    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val translationParams = LinearLayout.LayoutParams(WRAP, WRAP)
        translationParams.bottomMargin = dp(PANEL_GAP_DP).toInt()
        addView(translation.view, translationParams)
        addView(panel, LinearLayout.LayoutParams(WRAP, WRAP))
    }

    private val root = FrameLayout(context).apply {
        visibility = View.GONE
        // Never take focus: keys are routed explicitly by LingoController.
        isFocusable = false
        addView(
            column,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(BOTTOM_MARGIN_DP).toInt()
                val side = dp(SIDE_MARGIN_DP).toInt()
                leftMargin = side
                rightMargin = side
            },
        )
    }

    private var text: String = ""
    private var selection: WordSelection? = null
    private var touchMode = false
    private var canSave = false

    /** Word under the finger when it went down, while dragging over the line. */
    private var dragAnchor: Int? = null
    private var dragCurrent: Int? = null

    init {
        lineView.setOnTouchListener { _, event -> onLineTouch(event) }
        root.setOnTouchListener { _, event -> onOutsideTouch(event) }
    }

    val isShowing: Boolean get() = root.visibility == View.VISIBLE

    /**
     * Adds the overlay on top of [container] (once) and shows [selection] for [text].
     * [touch]: opened with a tap, so the hint explains touch instead of the remote's keys.
     */
    fun show(container: ViewGroup, text: String, selection: WordSelection, touch: Boolean = false) {
        if (root.parent !== container) {
            (root.parent as? ViewGroup)?.removeView(root)
            container.addView(root, ViewGroup.LayoutParams(MATCH, MATCH))
        }
        this.text = text
        this.selection = selection
        touchMode = touch
        setCanSave(false)
        render()
        root.visibility = View.VISIBLE
        root.bringToFront()
    }

    /** Switches the hint between "OK translate" and "OK save" (touch has its own hint). */
    fun setCanSave(canSave: Boolean) {
        this.canSave = canSave
        hintView.setText(
            when {
                touchMode -> R.string.lingo_touch_hint
                canSave -> R.string.lingo_picker_hint_save
                else -> R.string.lingo_picker_hint
            },
        )
    }

    fun hide() {
        root.visibility = View.GONE
        translation.hide()
        selection = null
        dragAnchor = null
        dragCurrent = null
    }

    private fun onLineTouch(event: MotionEvent): Boolean {
        val current = selection ?: return false
        val word = lineView.offsetAt(event.x, event.y)?.let(current::wordAt)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragAnchor = word ?: return false
                dragCurrent = word
                touchListener?.onWordsTouched(word, word, done = false)
            }
            MotionEvent.ACTION_MOVE -> {
                val anchor = dragAnchor ?: return true
                if (word != null && word != dragCurrent) {
                    dragCurrent = word
                    touchListener?.onWordsTouched(anchor, word, done = false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val anchor = dragAnchor ?: return true
                touchListener?.onWordsTouched(anchor, dragCurrent ?: anchor, done = true)
                dragAnchor = null
                dragCurrent = null
                lineView.performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragAnchor = null
                dragCurrent = null
            }
        }
        return true
    }

    /** Touches nothing else took: a tap (not a drag) on the video. */
    private fun onOutsideTouch(event: MotionEvent): Boolean {
        if (!isShowing) return false
        if (event.actionMasked == MotionEvent.ACTION_UP && event.eventTime - event.downTime < TAP_TIMEOUT_MS) {
            root.performClick()
            touchListener?.onOutsideTap()
        }
        return true
    }

    /** Character offset under ([x], [y]) in view coordinates; null outside the drawn text. */
    private fun TextView.offsetAt(x: Float, y: Float): Int? {
        val textLayout = layout ?: return null
        val localY = (y - totalPaddingTop + scrollY).toInt()
        if (localY < 0 || localY > textLayout.height) return null
        val lineIndex = textLayout.getLineForVertical(localY)
        val localX = x - totalPaddingLeft + scrollX
        val slop = dp(TOUCH_SLOP_DP)
        if (localX < textLayout.getLineLeft(lineIndex) - slop || localX > textLayout.getLineRight(lineIndex) + slop) {
            return null
        }
        return textLayout.getOffsetForHorizontal(lineIndex, localX)
    }

    /** Widest the translation text may get: a share of the screen, so long lines wrap. */
    val translationMaxWidthPx: Int
        get() = (context.resources.displayMetrics.widthPixels * TRANSLATION_WIDTH_SHARE).toInt()

    /** Re-draws highlights after the selection changed. */
    fun render() {
        val current = selection ?: return
        val spannable = SpannableString(text)
        for (token in current.tokens) {
            if (!token.selectable && token.text.any(Char::isLetter)) {
                spannable.setSpan(ForegroundColorSpan(DIMMED_COLOR), token.start, token.end, EXCLUSIVE)
            }
        }
        current.range?.let { range ->
            val end = range.last + 1
            spannable.setSpan(BackgroundColorSpan(HIGHLIGHT_COLOR), range.first, end, EXCLUSIVE)
            spannable.setSpan(ForegroundColorSpan(Color.BLACK), range.first, end, EXCLUSIVE)
        }
        lineView.text = spannable
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value * scale, context.resources.displayMetrics)

    private companion object {
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val EXCLUSIVE = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

        const val LINE_TEXT_SP = 30f
        const val HINT_TEXT_SP = 14f
        const val PANEL_PADDING_H_DP = 24f
        const val PANEL_PADDING_V_DP = 14f
        const val PANEL_CORNER_DP = 12f
        const val HINT_GAP_DP = 8f
        const val BOTTOM_MARGIN_DP = 36f
        const val SIDE_MARGIN_DP = 48f
        const val PANEL_GAP_DP = 12f
        const val TRANSLATION_WIDTH_SHARE = 0.6f
        const val TOUCH_SLOP_DP = 12f
        const val TAP_TIMEOUT_MS = 500L

        const val PANEL_COLOR = 0xCC101418.toInt()
        const val HINT_COLOR = 0xFFB0B8C0.toInt()
        const val DIMMED_COLOR = 0xFF8A939C.toInt()
        const val HIGHLIGHT_COLOR = 0xFFFFD54F.toInt()
    }
}
