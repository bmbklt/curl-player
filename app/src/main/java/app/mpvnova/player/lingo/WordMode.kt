package app.mpvnova.player.lingo

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.R
import app.mpvnova.player.hideControls
import app.mpvnova.player.lingo.subtitle.SubtitleLineSource
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.text.Tokenizer
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.lingo.ui.WordPickerOverlay
import app.mpvnova.player.lingo.ui.WordSelection
import app.mpvnova.player.mpvGetPropertyBoolean
import app.mpvnova.player.mpvGetPropertyDouble
import app.mpvnova.player.mpvSetPropertyAsync
import app.mpvnova.player.noteScreensaverActivity
import app.mpvnova.player.showToast
import app.mpvnova.player.skipButtonVisible
import app.mpvnova.player.togglePauseFromUser

/**
 * Word mode: long-press OK while the player controls are hidden → playback pauses and the
 * current subtitle line is shown with a selectable word.
 *
 * Key handling runs before mpvNova's own (see [handleKey]). Outside word mode only the
 * confirm key is touched, and only while the controls are hidden: a short press still
 * toggles pause (on release instead of on press), a long press opens word mode.
 */
internal class WordMode(
    private val activity: MPVActivity,
    private val subtitles: SubtitleLineSource,
    private val tokenizer: Tokenizer,
    /** Called when the user confirms a selection: (selection, line it came from). */
    private val onSelected: (WordSelection, SubtitleTrackLine) -> Unit,
    /** Called when the selection moves or word mode closes: a running lookup is stale. */
    private val onSelectionChanged: () -> Unit,
    /** Called on OK while a lookup for the current selection is shown: save it. */
    private val onSave: (LookupResult, SubtitleTrackLine) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val overlay by lazy { WordPickerOverlay(activity) }
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()

    private var trackingConfirmPress = false

    /** Key whose remaining repeats and release belong to an action we already took. */
    private var swallowKeyCode: Int? = null

    private var line: SubtitleTrackLine? = null
    private var selection: WordSelection? = null
    private var previousSubVisibility: Boolean? = null

    /** Lookup shown for the current selection, and what happened to it since (saved, ...). */
    private var shownResult: LookupResult? = null
    private var note: CharSequence? = null

    val isActive: Boolean get() = selection != null

    private val longPressRunnable = Runnable {
        if (!trackingConfirmPress) return@Runnable
        trackingConfirmPress = false
        if (!activity.hasWindowFocus() || !activity.activityIsForeground) return@Runnable
        swallowKeyCode = KeyEvent.KEYCODE_DPAD_CENTER
        enter()
    }

    /** Returns true if the event was consumed. Call first in MPVActivity.dispatchKeyEvent. */
    fun handleKey(ev: KeyEvent): Boolean {
        swallowKeyCode?.let { code ->
            if (sameKey(ev.keyCode, code)) {
                if (ev.action == KeyEvent.ACTION_UP) swallowKeyCode = null
                return true
            }
        }
        val consumed = when {
            isActive -> handleActiveKey(ev)
            isConfirmKey(ev.keyCode) -> handleConfirmWhileWatching(ev)
            else -> false
        }
        // Consumed keys skip mpvNova's own handling, which would note this activity.
        if (consumed) activity.noteScreensaverActivity()
        return consumed
    }

    /** Leaves word mode without resuming playback (activity stopped, file changed, ...). */
    fun cancel() {
        cancelConfirmTracking()
        if (isActive) exit(resume = false)
    }

    /**
     * The player came back to the front (e.g. the AnkiDroid permission dialog closed). Its
     * resume path refreshes the UI and may bring the controls back over the picker, partly
     * from posted work, so check again shortly after.
     */
    fun onResumed() {
        if (!isActive) return
        val hide = Runnable { if (isActive) hideControlsIfVisible() }
        handler.post(hide)
        handler.postDelayed(hide, RESUME_RECHECK_MS)
    }

    /** mpv reported a pause change; keep the player controls from covering the picker. */
    fun onPauseChanged(paused: Boolean) {
        if (paused && isActive) handler.post { if (isActive) hideControlsIfVisible() }
    }

    private fun handleConfirmWhileWatching(ev: KeyEvent): Boolean {
        if (!trackingConfirmPress && !(ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0 && canStart())) {
            return false
        }
        when (ev.action) {
            KeyEvent.ACTION_DOWN -> if (ev.repeatCount == 0) {
                trackingConfirmPress = true
                handler.postDelayed(longPressRunnable, longPressTimeoutMs)
            } else {
                // Key auto-repeat means the button is held: open now rather than racing the timer.
                handler.removeCallbacks(longPressRunnable)
                longPressRunnable.run()
            }
            KeyEvent.ACTION_UP -> {
                // Released before the long-press timeout: behave like upstream's OK.
                cancelConfirmTracking()
                activity.togglePauseFromUser()
            }
        }
        return true
    }

    private fun handleActiveKey(ev: KeyEvent): Boolean {
        if (ev.keyCode in PASS_THROUGH_KEYS) return false
        val current = selection ?: return false
        if (ev.action == KeyEvent.ACTION_UP) {
            // Back acts on release so its release can't reach the activity and close the player.
            if (ev.keyCode == KeyEvent.KEYCODE_BACK || ev.keyCode == KeyEvent.KEYCODE_ESCAPE) exit(resume = false)
            return true
        }
        if (ev.action != KeyEvent.ACTION_DOWN) return true
        val changed = when (ev.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> current.previous()
            KeyEvent.KEYCODE_DPAD_RIGHT -> current.next()
            KeyEvent.KEYCODE_DPAD_UP -> current.extend()
            KeyEvent.KEYCODE_DPAD_DOWN -> current.shrink()
            else -> {
                handleActiveAction(ev, current)
                false
            }
        }
        if (changed) {
            overlay.render()
            clearLookup()
            onSelectionChanged()
        }
        return true
    }

    private fun handleActiveAction(ev: KeyEvent, current: WordSelection) {
        if (ev.repeatCount > 0) return
        when {
            isConfirmKey(ev.keyCode) -> line?.let { pickLine ->
                val shown = shownResult
                if (shown?.entry != null && shown.request.selection == current.selectedText) {
                    onSave(shown, pickLine)
                } else {
                    onSelected(current, pickLine)
                }
            }
            ev.keyCode in RESUME_KEYS -> {
                swallowKeyCode = ev.keyCode
                exit(resume = true)
            }
        }
    }

    private fun canStart(): Boolean = with(activity) {
        isBindingInitialized &&
            activityIsForeground &&
            binding.controls.visibility != View.VISIBLE &&
            btnSelected == -1 &&
            !skipButtonVisible
    }

    private fun enter() {
        val position = mpvGetPropertyDouble("time-pos/full") ?: mpvGetPropertyDouble("time-pos")
        val pickLine = subtitles.lineForLookup(position)
        if (pickLine == null) {
            activity.showToast(activity.getString(R.string.lingo_no_subtitle_line))
            return
        }
        val tokens = tokenizer.tokenize(pickLine.text, pickLine.language)
        val pick = WordSelection(pickLine.text, tokens)
        if (pick.isEmpty) {
            activity.showToast(activity.getString(R.string.lingo_no_words_in_line))
            return
        }
        line = pickLine
        selection = pick
        mpvSetPropertyAsync("pause", true)
        previousSubVisibility = mpvGetPropertyBoolean("sub-visibility")
        mpvSetPropertyAsync("sub-visibility", false)
        hideControlsIfVisible()
        overlay.show(activity.binding.root, pickLine.text, pick)
        if (BuildConfig.DEBUG) Log.d(TAG, "word mode on [${pickLine.language}] \"${pickLine.text}\"")
    }

    /** Shows (or refreshes) the lookup result above the line. */
    fun showLookup(result: LookupResult) {
        if (!isActive) return
        if (shownResult?.request != result.request) note = null
        shownResult = result
        overlay.translation.show(result, overlay.translationMaxWidthPx, note)
        overlay.setCanSave(result.entry != null)
    }

    /** Shows what happened to the shown lookup (saving, saved, ...) under it. */
    fun showNote(text: CharSequence) {
        val shown = shownResult ?: return
        if (!isActive) return
        note = text
        overlay.translation.show(shown, overlay.translationMaxWidthPx, note)
    }

    private fun clearLookup() {
        shownResult = null
        note = null
        overlay.translation.hide()
        overlay.setCanSave(false)
    }

    private fun exit(resume: Boolean) {
        onSelectionChanged()
        shownResult = null
        note = null
        overlay.hide()
        selection = null
        line = null
        mpvSetPropertyAsync("sub-visibility", previousSubVisibility ?: true)
        previousSubVisibility = null
        if (resume) mpvSetPropertyAsync("pause", false)
        if (BuildConfig.DEBUG) Log.d(TAG, "word mode off (resume=$resume)")
    }

    private fun hideControlsIfVisible() {
        if (activity.isBindingInitialized && activity.binding.controls.visibility == View.VISIBLE) {
            activity.hideControls()
        }
    }

    private fun cancelConfirmTracking() {
        trackingConfirmPress = false
        handler.removeCallbacks(longPressRunnable)
    }

    private companion object {
        const val TAG = "Lingo"
        const val RESUME_RECHECK_MS = 400L

        val CONFIRM_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
        )

        /** Keys word mode never takes: volume stays with the system. */
        val PASS_THROUGH_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
        )

        /** Media keys that close word mode and continue playback. */
        val RESUME_KEYS = setOf(
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        )

        fun isConfirmKey(keyCode: Int) = keyCode in CONFIRM_KEYS

        /** All confirm keys count as one key, so an ENTER release ends a CENTER swallow too. */
        fun sameKey(a: Int, b: Int) = a == b || (isConfirmKey(a) && isConfirmKey(b))
    }
}
