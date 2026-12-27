package app.mpvnova.player.lingo.launch

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import app.mpvnova.player.END_REASON_ERROR
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvEvent
import app.mpvnova.player.MpvEventObserver
import app.mpvnova.player.R
import app.mpvnova.player.addMpvObserver
import app.mpvnova.player.handleNewIntent
import app.mpvnova.player.lingo.video.HardwareDecoders
import app.mpvnova.player.mpvGetPropertyBoolean
import app.mpvnova.player.mpvGetPropertyInt
import app.mpvnova.player.mpvGetPropertyString
import app.mpvnova.player.mpvSetPropertyString
import app.mpvnova.player.removeMpvObserver
import app.mpvnova.player.showToast

/**
 * Plays a link the way the app that sent it asks for: with its HTTP headers, and in a lower
 * quality when the device can't decode the one it chose (e.g. 4K AV1 on a box without an AV1
 * decoder, which would only show a black screen or a slide show).
 */
internal class StreamLaunch(private val activity: MPVActivity) : MpvEventObserver {

    /** The user's own values (mpv.conf) of the options headers replace. */
    private var ownOptions: Map<String, String>? = null

    /** Headers the current link came with. */
    var headers: Map<String, String> = emptyMap()
        private set

    fun attach() {
        addMpvObserver(this)
        applyHeaders(activity.intent)
    }

    fun detach() = removeMpvObserver(this)

    /** Before mpv opens the intent's link. Links without headers get the user's own options back. */
    fun applyHeaders(intent: Intent) {
        headers = StreamHeaders.parse(runCatching { intent.getStringArrayExtra(StreamHeaders.EXTRA) }.getOrNull())
        if (headers.isEmpty() && ownOptions == null) return
        val own = ownOptions
            ?: StreamHeaders.OPTIONS.associateWith { mpvGetPropertyString(it).orEmpty() }.also { ownOptions = it }
        (own + StreamHeaders.mpvOptions(headers)).forEach { (name, value) -> mpvSetPropertyString(name, value) }
        Log.i(TAG, "stream headers: ${headers.keys}")
    }

    /** The player is about to close because the link didn't open: without a word it looks like a crash. */
    fun onPlaybackEnded(reason: Long?) {
        if (reason != END_REASON_ERROR) return
        activity.runOnUiThread {
            Toast.makeText(activity.applicationContext, R.string.lingo_stream_not_opened, Toast.LENGTH_LONG).show()
        }
    }

    override fun event(eventId: Int) {
        if (eventId == MpvEvent.MPV_EVENT_FILE_LOADED) checkDecoder()
    }

    override fun eventProperty(property: String) = Unit
    override fun eventProperty(property: String, value: Long) = Unit
    override fun eventProperty(property: String, value: Boolean) = Unit
    override fun eventProperty(property: String, value: Double) = Unit
    override fun eventProperty(property: String, value: String) = Unit

    private fun checkDecoder() {
        val track = "current-tracks/video"
        val codec = mpvGetPropertyString("$track/codec") ?: return
        val width = mpvGetPropertyInt("$track/demux-w") ?: 0
        val height = mpvGetPropertyInt("$track/demux-h") ?: 0
        // Up to Full HD even an old box's processor keeps up (Mi Box S: 1080p AV1 without drops).
        val processorCopes = width * height <= FULL_HD_PIXELS
        if (processorCopes || mpvGetPropertyBoolean("$track/image") == true || HardwareDecoders.supports(codec)) return
        val path = mpvGetPropertyString("path")
        activity.runOnUiThread { playLowerQuality(path, codec.uppercase(), "$width×$height") }
    }

    private fun playLowerQuality(path: String?, codec: String, size: String) {
        val intent = activity.intent
        // Another video may have been opened meanwhile.
        if (activity.isFinishing || intent.dataString != path) return
        val qualities = StreamQualities.parse(intent.getStringExtra(LaunchExtras.EXTRA_QUALITIES))
        val lower = StreamQualities.lower(qualities, path, FULL_HD_HEIGHT)
        Log.i(TAG, "no $codec decoder for $size, instead: ${lower?.name}")
        if (lower == null) {
            activity.showToast(activity.getString(R.string.lingo_stream_no_decoder, codec, size))
            return
        }
        activity.showToast(activity.getString(R.string.lingo_stream_lower_quality, codec, lower.name))
        val next = Intent(intent).setDataAndType(Uri.parse(lower.url), intent.type)
        activity.intent = next
        activity.handleNewIntent(next)
    }

    private companion object {
        const val TAG = "Lingo"
        const val FULL_HD_PIXELS = 1920 * 1088
        const val FULL_HD_HEIGHT = 1080
    }
}
