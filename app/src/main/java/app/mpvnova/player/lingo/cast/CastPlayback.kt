package app.mpvnova.player.lingo.cast

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import app.mpvnova.player.EXTRA_RECENT_ORIGIN
import app.mpvnova.player.EXTRA_RECENT_SOURCE_LABEL
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.MpvRuntimeOwnership
import app.mpvnova.player.RecentOrigin
import app.mpvnova.player.finishWithResult
import app.mpvnova.player.lingo.launch.StreamHeaders

/** Marks streams from a phone and YouTube videos: the subtitles chosen there win over the player's own rules. */
internal const val EXTRA_LINGO_CAST = "app.mpvnova.player.lingo.CAST"

/** Opens the player on the TV for a stream sent by a phone. */
internal object CastPlayback {
    private const val CLOSE_TIMEOUT_MS = 12_000L
    private const val OPEN_TIMEOUT_MS = 12_000L
    private const val CHECK_MS = 100L
    private const val WAKE_MS = 10_000L
    private const val WAKE_SETTLE_MS = 2_000L
    private const val FROM_START_MS = 1_000L

    /** Off the main thread: waits until a film that is still playing here has been closed. */
    fun play(context: Context, stream: CastStream, phone: String): CastReply {
        if (!CastReceiver.canOpenScreens) return CastReply.NOT_OPEN
        wakeScreen(context)
        // libmpv exists once per process: the new player is refused until the old one is gone.
        // Finishing (rather than reusing) it also gives an app like HDRezka its position back.
        Handler(Looper.getMainLooper()).post {
            CastReceiver.players.toList().forEach { it.finishWithResult(Activity.RESULT_OK, includeTimePos = true) }
        }
        val free = waitUntil(CLOSE_TIMEOUT_MS) { !MpvRuntimeOwnership.hasOwner() }
        if (free) context.startActivity(playerIntent(context, stream, phone))
        return when {
            !free -> CastReply.BUSY
            waitUntil(OPEN_TIMEOUT_MS) { MpvRuntimeOwnership.hasOwner() } -> CastReply.PLAYING
            else -> CastReply.FAILED
        }
    }

    private fun playerIntent(context: Context, stream: CastStream, phone: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(stream.url)).apply {
            setClass(context, MPVActivity::class.java)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            stream.title?.let { putExtra("title", it) }
            // Always explicit: the TV may remember another position for this link.
            if (stream.positionMs < FROM_START_MS) {
                putExtra("from_start", true)
            } else {
                putExtra("position", stream.positionMs)
            }
            if (stream.subtitles.isNotEmpty()) {
                putExtra("subs", stream.subtitles.map { Uri.parse(it.url) }.toTypedArray())
                putExtra("subs.name", stream.subtitles.map { it.title.orEmpty() }.toTypedArray())
                val selected = stream.subtitles.filter { it.selected }.map { Uri.parse(it.url) }
                putExtra("subs.enable", selected.toTypedArray())
            }
            if (stream.headers.isNotEmpty()) putExtra(StreamHeaders.EXTRA, StreamHeaders.flatten(stream.headers))
            putExtra(EXTRA_LINGO_CAST, true)
            putExtra(EXTRA_RECENT_ORIGIN, RecentOrigin.OPEN_URL.wireValue)
            putExtra(EXTRA_RECENT_SOURCE_LABEL, phone)
        }

    /**
     * A box on standby would otherwise play to a dark screen. Waits until the screen is on: a
     * player opened while it wakes up is paused by Android right away. Off the main thread.
     */
    @Suppress("DEPRECATION") // the replacement needs an activity, which doesn't start on a dark screen
    fun wakeScreen(context: Context) {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isInteractive) return
        power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "curl:cast",
        ).acquire(WAKE_MS)
        waitUntil(WAKE_MS) { power.isInteractive }
        Thread.sleep(WAKE_SETTLE_MS)
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) return false
            Thread.sleep(CHECK_MS)
        }
        return true
    }
}
