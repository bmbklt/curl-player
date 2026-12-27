package app.mpvnova.player.preferences

import android.app.Dialog
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import app.mpvnova.player.R
import app.mpvnova.player.databinding.DialogAppUpdateBinding

// Curl Player: the update dialog on phones, upright and sideways, and the download's percentage.

private const val PERCENT = 100

/** Keeps the dialog's size right when the phone is turned and its buttons inside the dialog. */
internal fun DialogAppUpdateBinding.fitUpdateDialog(dialog: Dialog) {
    val gap = (updatePrimaryButton.layoutParams as LinearLayout.LayoutParams).marginStart
    updateActions.addOnLayoutChangeListener { row, left, _, right, _, oldLeft, _, oldRight, _ ->
        if (right - left != oldRight - oldLeft) row.post { arrangeButtons(right - left, gap) }
    }
    val app = root.context.applicationContext
    val onTurn = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            // After the activity itself has taken the new configuration.
            root.post { if (dialog.isShowing) dialog.sizeAsTvPanel() }
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = app.registerComponentCallbacks(onTurn)
        override fun onViewDetachedFromWindow(view: View) = app.unregisterComponentCallbacks(onTurn)
    })
}

/** Side by side if they fit, else below each other. */
private fun DialogAppUpdateBinding.arrangeButtons(width: Int, gap: Int) {
    val buttons = updateActions.children.filter { it.isVisible }.toList()
    val needed = buttons.sumOf {
        it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        it.measuredWidth
    } + gap * (buttons.size - 1)
    val stacked = needed > width
    updateActions.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    buttons.forEachIndexed { index, button ->
        button.layoutParams = (button.layoutParams as LinearLayout.LayoutParams).apply {
            this.width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            marginStart = if (stacked || index == 0) 0 else gap
            topMargin = if (stacked && index > 0) gap / 2 else 0
        }
    }
}

/** From the download's thread, for every piece that arrives. */
internal fun AppUpdateManager.showDownloadProgress(downloaded: Long, total: Long) {
    val percent = (downloaded * PERCENT / total.coerceAtLeast(1)).toInt()
    if (percent == shownDownloadPercent) return
    shownDownloadPercent = percent
    activity.runOnUiThread {
        val dialog = busyDialog ?: return@runOnUiThread
        dialog.findViewById<ProgressBar>(R.id.updateProgress)?.apply {
            isIndeterminate = false
            progress = percent
        }
        dialog.findViewById<TextView>(R.id.updateProgressText)?.apply {
            isVisible = true
            text = activity.getString(
                R.string.lingo_update_progress,
                percent,
                Formatter.formatShortFileSize(activity, downloaded),
                Formatter.formatShortFileSize(activity, total),
            )
        }
    }
}
