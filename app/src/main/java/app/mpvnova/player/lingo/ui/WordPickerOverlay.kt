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
 */
class WordPickerOverlay(private val context: Context) {

    private val lineView = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LINE_TEXT_SP)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setShadowLayer(dp(2f), 0f, dp(1f), Color.BLACK)
        setLineSpacing(dp(4f), 1f)
    }

    private val hintView = TextView(context).apply {
        setTextColor(HINT_COLOR)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_TEXT_SP)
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
    }

    /** Translation of the selection, shown above the line once the user presses OK. */
    val translation = TranslationPanel(context)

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

    val isShowing: Boolean get() = root.visibility == View.VISIBLE

    /** Adds the overlay on top of [container] (once) and shows [selection] for [text]. */
    fun show(container: ViewGroup, text: String, selection: WordSelection) {
        if (root.parent !== container) {
            (root.parent as? ViewGroup)?.removeView(root)
            container.addView(root, ViewGroup.LayoutParams(MATCH, MATCH))
        }
        this.text = text
        this.selection = selection
        setCanSave(false)
        render()
        root.visibility = View.VISIBLE
        root.bringToFront()
    }

    /** Switches the hint between "OK translate" and "OK save". */
    fun setCanSave(canSave: Boolean) {
        hintView.setText(if (canSave) R.string.lingo_picker_hint_save else R.string.lingo_picker_hint)
    }

    fun hide() {
        root.visibility = View.GONE
        translation.hide()
        selection = null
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
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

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

        const val PANEL_COLOR = 0xCC101418.toInt()
        const val HINT_COLOR = 0xFFB0B8C0.toInt()
        const val DIMMED_COLOR = 0xFF8A939C.toInt()
        const val HIGHLIGHT_COLOR = 0xFFFFD54F.toInt()
    }
}
