package app.mpvnova.player.lingo.cards

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import app.mpvnova.player.R
import app.mpvnova.player.databinding.DialogSettingsConfirmationBinding
import app.mpvnova.player.preferences.styleAsTvPanel
import java.util.concurrent.Executors

/**
 * Connects this device to Curl Cards: shows a 6-digit code to send to the Telegram bot (or, on
 * phones and tablets, a button that opens the bot with it) and waits until the bot has it.
 */
internal class CurlCardsPairingDialog(
    private val activity: Activity,
    private val url: String,
    private val account: CurlCardsAccount,
    private val onConnected: () -> Unit,
) {
    private val api = CurlCardsApi(url)
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private val binding = DialogSettingsConfirmationBinding.inflate(activity.layoutInflater)
    private val dialog = AlertDialog.Builder(activity).setView(binding.root).create()

    /** Main thread only. */
    private var closed = false

    fun show() {
        binding.confirmationTitle.setText(R.string.lingo_cards_connect_title)
        binding.confirmationMessage.setText(R.string.lingo_cards_connecting)
        binding.confirmationConfirmBtn.visibility = View.GONE
        binding.confirmationCancelBtn.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            closed = true
            main.removeCallbacksAndMessages(null)
            network.shutdown()
        }
        dialog.show()
        dialog.styleAsTvPanel()
        fitNarrowScreen()
        binding.confirmationCancelBtn.requestFocus()
        inBackground({ api.startPairing(deviceName()) }, ::showCode) { error ->
            binding.confirmationMessage.text = activity.getString(R.string.lingo_cards_unreachable, error.message)
        }
    }

    /** Upstream's dialogs take half the screen, too narrow for two buttons on an upright phone. */
    private fun fitNarrowScreen() {
        val metrics = activity.resources.displayMetrics
        if (metrics.widthPixels / metrics.density >= NARROW_DP) return
        val width = (metrics.widthPixels * NARROW_WIDTH).toInt()
        dialog.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showCode(pairing: CurlCardsApi.Pairing) {
        val code = pairing.code.chunked(CODE_GROUP).joinToString(" ")
        val text = SpannableStringBuilder(activity.getString(R.string.lingo_cards_send_code, pairing.bot))
        text.append("\n\n")
        val start = text.length
        text.append(code)
        text.setSpan(RelativeSizeSpan(CODE_SCALE), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        binding.confirmationMessage.text = text
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            binding.confirmationConfirmBtn.visibility = View.VISIBLE
            binding.confirmationConfirmBtn.setText(R.string.lingo_cards_open_telegram)
            binding.confirmationConfirmBtn.setOnClickListener { openBot(pairing) }
        }
        pollLater(pairing)
    }

    private fun pollLater(pairing: CurlCardsApi.Pairing) {
        main.postDelayed({ poll(pairing) }, POLL_MS)
    }

    private fun poll(pairing: CurlCardsApi.Pairing) {
        inBackground({ api.pairingStatus(pairing.secret) }, { status ->
            when (status) {
                CurlCardsApi.PairingStatus.Waiting -> pollLater(pairing)
                CurlCardsApi.PairingStatus.Expired -> {
                    binding.confirmationMessage.setText(R.string.lingo_cards_code_expired)
                    binding.confirmationConfirmBtn.visibility = View.GONE
                }
                is CurlCardsApi.PairingStatus.Linked -> {
                    account.connect(CurlCardsAccount.Connection(url, status.token, pairing.bot))
                    dialog.dismiss()
                    onConnected()
                }
            }
        }) { pollLater(pairing) } // a dropped connection: the code is still valid
    }

    private fun openBot(pairing: CurlCardsApi.Pairing) {
        val link = Uri.parse("https://t.me/${pairing.bot}?start=link_${pairing.code}")
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, link))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, link.toString(), Toast.LENGTH_LONG).show()
        }
    }

    private fun <T> inBackground(work: () -> T, done: (T) -> Unit, failed: (CurlCardsException) -> Unit) {
        if (closed) return
        network.execute {
            val result = try {
                Result.success(work())
            } catch (e: CurlCardsException) {
                Result.failure(e)
            }
            main.post {
                if (!closed) result.fold(done) { failed(it as CurlCardsException) }
            }
        }
    }

    /** The name the user gave the device ("Redmi Pad"), as shown in the bot's list. */
    private fun deviceName(): String =
        Settings.Global.getString(activity.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private companion object {
        const val POLL_MS = 2_000L
        const val CODE_GROUP = 3
        const val NARROW_DP = 600
        const val NARROW_WIDTH = 0.9f
        const val CODE_SCALE = 2.6f
    }
}
