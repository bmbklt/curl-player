package app.mpvnova.player.lingo.cast

import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import app.mpvnova.player.LanUrlShareServer
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.PlayerDialogLayout
import app.mpvnova.player.R
import app.mpvnova.player.Utils
import app.mpvnova.player.databinding.DialogSettingsChoiceBinding
import app.mpvnova.player.keepPlaybackForDialog
import app.mpvnova.player.lingo.lingoDeviceName
import app.mpvnova.player.mpvGetPropertyBoolean
import app.mpvnova.player.mpvGetPropertyInt
import app.mpvnova.player.mpvGetPropertyString
import app.mpvnova.player.mpvSetPropertyAsync
import app.mpvnova.player.showWidePlayerDialog
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.Executors

/** "Play on TV" in the phone's player: finds TVs with Curl Player and sends the stream to one. */
internal class CastDialog(private val activity: MPVActivity) {
    private val pairings = CastPairings(activity)
    private val client = CastClient()
    private val network = Executors.newCachedThreadPool()
    private val binding = DialogSettingsChoiceBinding.inflate(activity.layoutInflater)
    private val dialog = AlertDialog.Builder(activity).setView(binding.root).create()
    private val shown = LinkedHashMap<String, CastTarget>()

    /** Main thread only. */
    private var closed = false
    private var sending = false

    fun show() {
        val restore = activity.keepPlaybackForDialog()
        binding.choiceTitle.setText(R.string.lingo_btn_cast)
        binding.choiceListCard.visibility = View.GONE
        binding.choiceScroll.maxHeightPx = Utils.convertDp(activity, LIST_MAX_HEIGHT_DP)
        binding.choiceCancelBtn.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            closed = true
            network.shutdownNow()
            restore()
        }
        val url = mpvGetPropertyString("path")
        if (url == null || !CastLinks.canSend(url)) say(R.string.lingo_cast_not_a_stream) else search()
        activity.showWidePlayerDialog(dialog, PlayerDialogLayout(widthFraction = 0.7f, maxWidthDp = 480f))
        // A TV answers the first question only after its viewer does: don't let the phone lock.
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun search() {
        say(R.string.lingo_cast_searching)
        network.execute {
            val own = LanUrlShareServer.detectLanIpv4Address()
            // The TV used last answers first, also from outside this part of the network.
            val hosts = listOfNotNull(pairings.lastTarget?.host) + own?.let(CastClient::neighbours).orEmpty()
            client.find(hosts.distinct()) { target -> onMain { add(target) } }
            onMain {
                val nothing = activity.getString(R.string.lingo_cast_nothing_found).takeIf { shown.isEmpty() }
                if (!sending) say(nothing)
            }
        }
    }

    private fun add(target: CastTarget) {
        if (sending || shown.put(target.host, target) != null) return
        val row = activity.layoutInflater.inflate(R.layout.dialog_setting_option_item, binding.choiceRows, false)
        row.findViewById<TextView>(R.id.optionTitleText).text = target.name
        row.findViewById<TextView>(R.id.optionDetailText).text = target.host
        row.setOnClickListener { send(target) }
        binding.choiceRows.addView(row)
        binding.choiceListCard.visibility = View.VISIBLE
    }

    private fun send(target: CastTarget) {
        if (sending) return
        val stream = currentStream() ?: return
        sending = true
        binding.choiceListCard.visibility = View.GONE
        say(activity.getString(R.string.lingo_cast_sending, target.name))
        network.execute {
            val relays = try {
                CastRelays.open(stream, CastRelays.ownAddress(target), InetAddress.getByName(target.host))
            } catch (_: IOException) {
                onMain { finished(target, null, false) }
                return@execute
            }
            relays?.let { CastRelayService.start(activity.applicationContext, it) }
            val reply = client.play(target, pairings.token, activity.lingoDeviceName(), relays?.stream ?: stream)
            // Not on the main thread: also when the dialog was closed while the TV was asking.
            if (reply == CastReply.PLAYING) CastRelayService.keepOnly(relays) else relays?.let(CastRelayService::end)
            onMain { finished(target, reply, relays != null) }
        }
    }

    private fun finished(target: CastTarget, reply: CastReply?, relayed: Boolean) {
        if (reply == CastReply.PLAYING) {
            pairings.lastTarget = target
            mpvSetPropertyAsync("pause", true)
            dialog.dismiss()
            val text = if (relayed) R.string.lingo_cast_playing_relayed else R.string.lingo_cast_playing
            val length = if (relayed) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
            Toast.makeText(activity, activity.getString(text, target.name), length).show()
            return
        }
        sending = false
        binding.choiceListCard.visibility = View.VISIBLE
        say(
            when (reply) {
                CastReply.DENIED -> R.string.lingo_cast_denied
                CastReply.NO_ANSWER -> R.string.lingo_cast_no_answer
                CastReply.BUSY -> R.string.lingo_cast_busy
                CastReply.NOT_OPEN -> R.string.lingo_cast_not_open
                null -> R.string.lingo_cast_unreachable
                else -> R.string.lingo_cast_failed
            },
        )
    }

    private fun say(text: Int) = say(activity.getString(text))

    private fun say(text: String?) {
        binding.choiceMessage.visibility = if (text == null) View.GONE else View.VISIBLE
        binding.choiceMessage.text = text
    }

    /** The player may have been closed meanwhile, and the dialog's window with it. */
    private fun onMain(action: () -> Unit) =
        activity.runOnUiThread { if (!closed && !activity.isDestroyed) action() }

    /** What plays now, from where it is now, with the subtitles that came separately. */
    private fun currentStream(): CastStream? {
        val url = mpvGetPropertyString("path")?.takeIf(CastLinks::canSend) ?: return null
        val subtitles = (0 until (mpvGetPropertyInt("track-list/count") ?: 0)).mapNotNull { index ->
            val track = "track-list/$index"
            mpvGetPropertyString("$track/external-filename")
                ?.takeIf { mpvGetPropertyString("$track/type") == "sub" && CastLinks.canSend(it) }
                ?.let {
                    val selected = mpvGetPropertyBoolean("$track/selected") == true
                    CastSubtitle(it, mpvGetPropertyString("$track/title"), selected)
                }
        }
        val headers = activity.lingo.streamLaunch.headers
        return CastStream(url, activity.currentVideoTitle, activity.psc.position, subtitles, headers)
    }

    private companion object {
        const val LIST_MAX_HEIGHT_DP = 200f
    }
}
