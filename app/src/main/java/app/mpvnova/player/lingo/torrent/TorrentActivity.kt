package app.mpvnova.player.lingo.torrent

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import app.mpvnova.player.AppearanceTheme
import app.mpvnova.player.EXTRA_EXTERNAL_CALLER_PACKAGE
import app.mpvnova.player.ExternalPlayerActivity
import app.mpvnova.player.R
import app.mpvnova.player.UiScale
import app.mpvnova.player.Utils
import app.mpvnova.player.databinding.DialogSettingsChoiceBinding
import app.mpvnova.player.lingo.subtitle.PlaylistSubtitles
import app.mpvnova.player.lingo.subtitle.SpelledOutEpisode
import app.mpvnova.player.preferences.styleAsTvPanel
import app.mpvnova.player.resultExtraSummary
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Opens magnet links from other apps (LampaX, a browser): the TorrServe app downloads the torrent,
 * the player gets the file as an ordinary stream. The other app's extras go on to the player, and
 * the player's answer (where the viewer stopped) goes back to the app.
 */
internal class TorrentActivity : Activity() {
    private val server = TorrServer()
    private val worker: ExecutorService = Executors.newCachedThreadPool()
    private lateinit var binding: DialogSettingsChoiceBinding
    private var dialog: AlertDialog? = null

    @Volatile
    private var hash: String? = null
    private var playing = false
    private var waking = false

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(UiScale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        AppearanceTheme.applyPlayer(this)
        setTheme(R.style.PlayerTranslucentOverlay)
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        playing = savedInstanceState?.getBoolean(STATE_PLAYING) == true
        if (playing) return // the player is on top; its answer arrives in onActivityResult
        val magnet = intent.dataString
        if (magnet == null) {
            finish()
            return
        }
        showPanel(magnet)
        work { open(magnet) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_PLAYING, playing)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun showPanel(magnet: String) {
        binding = DialogSettingsChoiceBinding.inflate(layoutInflater)
        binding.choiceTitle.text =
            intent.getStringExtra("title") ?: magnetName(magnet) ?: getString(R.string.lingo_torrent_title)
        binding.choiceListCard.visibility = View.GONE
        binding.choiceScroll.maxHeightPx = Utils.convertDp(this, LIST_MAX_HEIGHT_DP)
        say(getString(R.string.lingo_torrent_connecting))
        val shown = AlertDialog.Builder(this).setView(binding.root).create()
        binding.choiceCancelBtn.setOnClickListener { shown.dismiss() }
        shown.setOnDismissListener { if (!playing) cancel() }
        dialog = shown
        shown.show()
        shown.styleAsTvPanel()
        shown.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.choiceCancelBtn.requestFocus()
    }

    private fun cancel() {
        hash?.let { dropped ->
            // Not on [worker]: it stops with this screen.
            Thread { runCatching { server.drop(dropped) } }.start()
        }
        finish()
    }

    private fun open(magnet: String) {
        if (server.answers()) find(magnet) else onMain { wakeTorrServe(magnet) }
    }

    /**
     * TorrServe starts its server when it is opened. It gets the link too: with a server elsewhere
     * in the network, which only TorrServe knows, the viewer can go on from its own window.
     */
    private fun wakeTorrServe(magnet: String, wait: Boolean = true) {
        val wake = Intent(Intent.ACTION_VIEW, Uri.parse(magnet)).setPackage(TORRSERVE)
            .putExtra("action", "choose") // don't start playing by itself
            .putExtra("title", intent.getStringExtra("title").orEmpty())
        try {
            startActivityForResult(wake, REQUEST_WAKE)
        } catch (_: ActivityNotFoundException) {
            fail(R.string.lingo_torrent_no_torrserve)
            return
        }
        waking = true
        if (!wait) return
        work {
            while (!server.answers()) Thread.sleep(POLL_MS)
            onMain {
                if (!waking) return@onMain
                waking = false
                finishActivity(REQUEST_WAKE)
                work { find(magnet) }
            }
        }
    }

    private fun find(magnet: String) {
        onMain { say(getString(R.string.lingo_torrent_searching, 0)) }
        val added = server.add(magnet, intent.getStringExtra("title")).hash
        hash = added
        val deadline = System.nanoTime() + SEARCH_SECONDS * NANOS
        var state = server.state(added)
        while (state.files.isEmpty()) {
            if (System.nanoTime() > deadline) {
                onMain { fail(R.string.lingo_torrent_nobody) }
                return
            }
            val peers = state.peers
            onMain { say(getString(R.string.lingo_torrent_searching, peers)) }
            Thread.sleep(POLL_MS)
            state = server.state(added)
        }
        val videos = TorrentChoice.videos(state.files)
        val file = TorrentChoice.pick(videos, magnetName(magnet), wantedEpisode())
        when {
            videos.isEmpty() -> onMain { fail(R.string.lingo_torrent_no_video) }
            file != null -> buffer(added, file)
            else -> onMain { choose(added, videos) }
        }
    }

    private fun wantedEpisode(): Episode? {
        val number = intent.getIntExtra(EXTRA_EPISODE, 0)
        if (number > 0) return Episode(intent.getIntExtra(EXTRA_SEASON, 1), number)
        return intent.getStringExtra("title")?.let(SpelledOutEpisode::parse)?.let { Episode(it.season, it.episode) }
    }

    private fun choose(hash: String, videos: List<TorrentFile>) {
        say(getString(R.string.lingo_torrent_choose))
        videos.forEach { file ->
            val row = layoutInflater.inflate(R.layout.dialog_setting_option_item, binding.choiceRows, false)
            row.findViewById<TextView>(R.id.optionTitleText).text = file.name
            row.findViewById<TextView>(R.id.optionDetailText).text = Formatter.formatShortFileSize(this, file.length)
            row.setOnClickListener {
                binding.choiceListCard.visibility = View.GONE
                binding.choiceCancelBtn.requestFocus()
                work { buffer(hash, file) }
            }
            binding.choiceRows.addView(row)
        }
        binding.choiceListCard.visibility = View.VISIBLE
        binding.choiceRows.getChildAt(0).requestFocus()
    }

    /** The player starts once enough is there; TorrServer goes on buffering behind it. */
    private fun buffer(hash: String, file: TorrentFile) {
        val preload: Future<*> = worker.submit {
            try {
                server.preload(hash, file)
            } catch (error: IOException) {
                Log.w(TAG, "Buffering ended early: ${error.message}") // the player reports what is wrong
            }
        }
        while (!preload.isDone) {
            val state = server.state(hash)
            val wanted = minOf(state.preloadSize, READY_BYTES)
            if (wanted in 1..state.preloadedBytes) break
            val percent = if (wanted > 0) state.preloadedBytes * PERCENT / wanted else 0
            onMain {
                val bytes = Formatter.formatShortFileSize(this, state.bytesPerSecond)
                val speed = getString(R.string.lingo_torrent_speed, bytes)
                say(getString(R.string.lingo_torrent_buffering, percent.toInt(), speed, state.peers))
            }
            Thread.sleep(POLL_MS)
        }
        onMain { play(server.streamUrl(hash, file)) }
    }

    private fun play(url: String) {
        PlaylistSubtitles.addCurrentEpisodeSubtitles(intent) // finds the episode by the magnet link
        val player = Intent(intent).apply {
            setPackage(null)
            setClass(this@TorrentActivity, ExternalPlayerActivity::class.java)
            action = Intent.ACTION_VIEW
            setDataAndType(Uri.parse(url), "video/*")
            flags = 0
            (callingPackage ?: referrer?.takeIf { it.scheme == "android-app" }?.host)
                ?.let { putExtra(EXTRA_EXTERNAL_CALLER_PACKAGE, it) }
        }
        playing = true
        startActivityForResult(player, REQUEST_PLAY)
        dialog?.dismiss()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when {
            requestCode == REQUEST_PLAY -> {
                val answer = answer(data)
                Log.v(TAG, "answer code=$resultCode ${answer.resultExtraSummary()}")
                setResult(resultCode, answer)
                finish()
            }
            requestCode == REQUEST_WAKE && waking -> {
                waking = false
                if (resultCode == RESULT_OK) finish() else retryAfterWake() // OK: TorrServe plays it itself
            }
        }
    }

    private fun retryAfterWake() = work {
        val magnet = intent.dataString
        if (magnet != null && server.answers()) find(magnet) else onMain { fail(R.string.lingo_torrent_no_server) }
    }

    /** The other app knows the magnet link, not the stream; torrent players answer in Longs. */
    private fun answer(data: Intent?): Intent = Intent(data?.action).setData(intent.data).apply {
        if (data == null) return@apply
        putExtra("position", data.getLongExtra("extra_position", 0))
        putExtra("duration", data.getLongExtra("extra_duration", 0))
        putExtra("end_by", data.getStringExtra("end_by"))
    }

    private fun say(text: String) {
        binding.choiceMessage.visibility = View.VISIBLE
        binding.choiceMessage.text = text
    }

    private fun fail(text: Int) {
        say(getString(text))
        binding.choiceCancelBtn.setText(R.string.update_close)
    }

    private fun work(job: () -> Unit) {
        worker.execute {
            try {
                job()
            } catch (_: TorrServerLocked) {
                onMain { intent.dataString?.let { wakeTorrServe(it, wait = false) } }
            } catch (error: IOException) {
                Log.w(TAG, "TorrServer failed", error)
                onMain { fail(R.string.lingo_torrent_failed) }
            } catch (_: InterruptedException) {
                // the viewer left
            }
        }
    }

    private fun onMain(action: () -> Unit) = runOnUiThread { if (!isFinishing && !isDestroyed) action() }

    private companion object {
        const val TAG = "LingoTorrent"
        const val TORRSERVE = "ru.yourok.torrserve"

        /** What DDD player's launchers (LampaX) say about an episode in a torrent. */
        const val EXTRA_SEASON = "top.rootu.dddplayer.start_season"
        const val EXTRA_EPISODE = "top.rootu.dddplayer.start_episode"

        const val STATE_PLAYING = "playing"
        const val REQUEST_WAKE = 1
        const val REQUEST_PLAY = 2
        const val POLL_MS = 700L
        const val SEARCH_SECONDS = 90L
        const val NANOS = 1_000_000_000L
        const val READY_BYTES = 32L * 1024 * 1024
        const val PERCENT = 100
        const val LIST_MAX_HEIGHT_DP = 260f

        /** The magnet's own name: a file or a release. */
        fun magnetName(magnet: String): String? =
            Uri.parse("magnet://?" + magnet.substringAfter('?', "")).getQueryParameter("dn")?.ifBlank { null }
    }
}
