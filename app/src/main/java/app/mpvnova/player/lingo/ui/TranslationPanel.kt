package app.mpvnova.player.lingo.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.mpvnova.player.R
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.transcribe.Transcribers
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.lingo.translate.LookupState

/**
 * Shows a lookup: the term with pronunciation and irregular forms, its meanings grouped
 * by part of speech, and the translation of the whole subtitle line.
 */
class TranslationPanel(private val context: Context) {

    private val scale = LingoUiScale.of(context)
    private val settings = LingoSettings(context)

    private val headerView = text(HEADER_SP, Color.WHITE, bold = true)

    /** Touch only: says the word or phrase aloud. */
    private val speakButton = ImageView(context).apply {
        setImageResource(R.drawable.lingo_ic_speaker)
        contentDescription = context.getString(R.string.lingo_touch_pronounce)
        val pad = dp(SPEAK_PADDING_DP).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(SPEAK_BACKGROUND)
        }
        visibility = View.GONE
    }

    private val headerRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(headerView, LinearLayout.LayoutParams(WRAP, WRAP))
        val size = dp(SPEAK_SIZE_DP).toInt()
        addView(speakButton, LinearLayout.LayoutParams(size, size).apply { marginStart = dp(SPEAK_GAP_DP).toInt() })
    }
    private val sensesView = text(BODY_SP, Color.WHITE).apply { setLineSpacing(dp(SENSE_LINE_GAP_DP), 1f) }
    private val lineView = text(LINE_SP, LINE_COLOR)
    private val statusView = text(STATUS_SP, MUTED_COLOR)
    private val noteView = text(NOTE_SP, ACCENT_COLOR, bold = true)

    /** Touch only: the remote saves with OK instead. */
    private val saveButton = text(SAVE_SP, Color.BLACK, bold = true).apply {
        setText(R.string.lingo_touch_save)
        gravity = Gravity.CENTER
        val padH = dp(SAVE_PADDING_H_DP).toInt()
        val padV = dp(SAVE_PADDING_V_DP).toInt()
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            setColor(ACCENT_COLOR)
            cornerRadius = dp(CORNER_DP)
        }
        visibility = View.GONE
    }

    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        val padH = dp(PADDING_H_DP).toInt()
        val padV = dp(PADDING_V_DP).toInt()
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            setColor(PANEL_COLOR)
            cornerRadius = dp(CORNER_DP)
        }
        addView(headerRow, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(sensesView, gapParams())
        addView(lineView, gapParams())
        addView(statusView, gapParams())
        addView(noteView, gapParams())
        addView(saveButton, gapParams())
    }

    /** Shows the Save button (touch word mode) while a saveable lookup is shown. */
    fun setSaveButton(onClick: (() -> Unit)?) {
        saveButton.setOnClickListener(onClick?.let { action -> View.OnClickListener { action() } })
        saveButton.visibility = if (onClick == null) View.GONE else View.VISIBLE
    }

    /** Shows the speaker button (touch word mode) next to the term. */
    fun setSpeakButton(onClick: (() -> Unit)?) {
        speakButton.setOnClickListener(onClick?.let { action -> View.OnClickListener { action() } })
        speakButton.visibility = if (onClick == null) View.GONE else View.VISIBLE
    }

    /** [note] is what happened to the term since (e.g. "Saved · added to Lingo::English"). */
    fun show(result: LookupResult, maxWidthPx: Int, note: CharSequence? = null) {
        listOf(headerView, sensesView, lineView, statusView, noteView).forEach { it.maxWidth = maxWidthPx }
        if (speakButton.visibility == View.VISIBLE) {
            headerView.maxWidth = maxWidthPx - dp(SPEAK_SIZE_DP + SPEAK_GAP_DP).toInt()
        }
        headerView.text = header(result)
        sensesView.setTextOrHide(senses(result))
        lineView.setTextOrHide(line(result))
        statusView.setTextOrHide(status(result))
        noteView.setTextOrHide(note)
        view.visibility = View.VISIBLE
    }

    fun hide() {
        view.visibility = View.GONE
        setSaveButton(null)
        setSpeakButton(null)
    }

    private fun header(result: LookupResult): CharSequence {
        if (result.request.isLineOnly) {
            return SpannableStringBuilder().appendStyled(
                context.getString(R.string.lingo_touch_pick_word),
                ForegroundColorSpan(MUTED_COLOR),
                StyleSpan(Typeface.NORMAL),
            )
        }
        val entry = result.entry
        val out = SpannableStringBuilder(result.request.selection)
        entry?.baseForm?.let { out.append("  →  ", ForegroundColorSpan(MUTED_COLOR), EXCLUSIVE).append(it) }
        pronunciation(result)?.let {
            out.append("   ")
            out.appendStyled(
                "[$it]",
                ForegroundColorSpan(MUTED_COLOR),
                StyleSpan(Typeface.NORMAL),
                RelativeSizeSpan(SMALL),
            )
        }
        result.forms?.let {
            out.append("     ")
            out.appendStyled(it.joinToString("  ·  "), ForegroundColorSpan(ACCENT_COLOR), RelativeSizeSpan(SMALL))
        }
        return out
    }

    /** The dictionary's pronunciation, in the learner's alphabet when that's on and possible. */
    private fun pronunciation(result: LookupResult): String? {
        val original = result.entry?.pronunciation ?: return null
        if (!settings.nativeTranscription) return original
        return Transcribers.native(original, result.request.pair) ?: original
    }

    private fun senses(result: LookupResult): CharSequence? {
        if (result.request.isLineOnly) return null
        val failed = result.entryState == LookupState.FAILED
        val entry = result.entry ?: return context.getString(
            if (failed) R.string.lingo_lookup_failed else R.string.lingo_lookup_loading,
        )
        if (entry.senses.isEmpty()) return entry.translation
        val out = SpannableStringBuilder()
        // The dictionary sometimes lists only an odd meaning (e.g. "are" → noun "ар", the unit).
        // Show the plain translation first when none of the listed meanings matches it.
        val plain = entry.translation?.trim().orEmpty()
        val missing = plain.isNotEmpty() &&
            !plain.equals(result.request.selection.trim(), ignoreCase = true) &&
            entry.senses.none { sense -> sense.terms.any { it.equals(plain, ignoreCase = true) } }
        if (missing) out.append(plain)
        entry.senses.take(MAX_SENSES).forEachIndexed { index, sense ->
            if (index > 0 || missing) out.append('\n')
            out.appendStyled(posLabel(sense.partOfSpeech), ForegroundColorSpan(MUTED_COLOR)).append("  ")
            out.append(sense.terms.take(MAX_TERMS).joinToString(", "))
        }
        return out
    }

    private fun line(result: LookupResult): CharSequence? = when (result.lineState) {
        LookupState.LOADING -> null
        LookupState.FAILED -> null
        else -> result.lineTranslation?.let { "«$it»" }
    }

    private fun status(result: LookupResult): CharSequence? {
        val offline = result.entryState == LookupState.FALLBACK || result.lineState == LookupState.FALLBACK
        val entryFailedOrSkipped = result.entryState == LookupState.FAILED || result.request.isLineOnly
        val bothFailed = entryFailedOrSkipped && result.lineState == LookupState.FAILED
        return when {
            bothFailed -> context.getString(R.string.lingo_status_unavailable)
            result.lineState == LookupState.LOADING && result.request.isLineOnly ->
                context.getString(R.string.lingo_status_translating_line)
            offline -> context.getString(R.string.lingo_status_offline)
            result.lineState == LookupState.LOADING && result.entry != null ->
                context.getString(R.string.lingo_status_translating_line)
            else -> null
        }
    }

    private fun posLabel(pos: String): String = POS_LABELS[pos] ?: pos

    private fun text(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * scale)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.START
    }

    private fun gapParams() = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(GAP_DP).toInt() }

    private fun TextView.setTextOrHide(value: CharSequence?) {
        text = value
        visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun SpannableStringBuilder.appendStyled(text: CharSequence, vararg spans: Any): SpannableStringBuilder {
        val start = length
        append(text)
        spans.forEach { setSpan(it, start, length, EXCLUSIVE) }
        return this
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value * scale, context.resources.displayMetrics)

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val EXCLUSIVE = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

        const val MAX_SENSES = 3
        const val MAX_TERMS = 6
        const val SMALL = 0.75f

        const val HEADER_SP = 26f
        const val BODY_SP = 20f
        const val LINE_SP = 20f
        const val STATUS_SP = 13f
        const val NOTE_SP = 16f
        const val SAVE_SP = 18f
        const val SAVE_PADDING_H_DP = 20f
        const val SAVE_PADDING_V_DP = 10f
        const val PADDING_H_DP = 22f
        const val PADDING_V_DP = 14f
        const val CORNER_DP = 12f
        const val GAP_DP = 8f
        const val SENSE_LINE_GAP_DP = 4f
        const val SPEAK_SIZE_DP = 44f
        const val SPEAK_PADDING_DP = 10f
        const val SPEAK_GAP_DP = 14f
        const val SPEAK_BACKGROUND = 0x33FFFFFF

        const val PANEL_COLOR = 0xE6101418.toInt()
        const val MUTED_COLOR = 0xFF9AA4AE.toInt()
        const val LINE_COLOR = 0xFFDDE3E8.toInt()
        const val ACCENT_COLOR = 0xFFFFD54F.toInt()

        val POS_LABELS = mapOf(
            "noun" to "noun",
            "verb" to "verb",
            "adjective" to "adj.",
            "adverb" to "adv.",
            "pronoun" to "pron.",
            "preposition" to "prep.",
            "conjunction" to "conj.",
            "interjection" to "interj.",
            "abbreviation" to "abbr.",
            "article" to "art.",
            "particle" to "part.",
            "phrase" to "phrase",
        )
    }
}
