package app.mpvnova.player.lingo.youtube

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.mpvnova.player.EXTRA_EXTERNAL_PLAYER_RESULT
import app.mpvnova.player.ExternalOpaquePlayerActivity
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.addOnloadOption
import app.mpvnova.player.lingo.cast.EXTRA_LINGO_CAST

/** The sound of a video whose link has only the picture. */
internal const val EXTRA_LINGO_SOUND = "app.mpvnova.player.lingo.SOUND"

/** Opens a YouTube video in the player and reads where the viewer stopped from its answer. */
internal object YouTubePlayback {
    private const val COMPLETED = "playback_completion"
    private const val NEAR_END_MS = 10_000L

    fun intent(context: Context, playable: PlayableVideo, positionMs: Long): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(playable.url)).apply {
            // Answers with the position, and stays out of "Recent": the links die within hours.
            setClass(context, ExternalOpaquePlayerActivity::class.java)
            putExtra(EXTRA_EXTERNAL_PLAYER_RESULT, true)
            putExtra("title", playable.video.title)
            if (positionMs > 0) putExtra("position", positionMs.toInt()) else putExtra("from_start", true)
            playable.soundUrl?.let { putExtra(EXTRA_LINGO_SOUND, it) }
            (playable.subtitles as? SubtitleResult.Ready)?.let { subtitles ->
                val uri = Uri.fromFile(subtitles.file)
                putExtra("subs", arrayOf(uri))
                putExtra("subs.name", arrayOf(subtitles.name))
                putExtra("subs.enable", arrayOf(uri))
                putExtra(EXTRA_LINGO_CAST, true)
            }
            (playable.subtitles as? SubtitleResult.Later)?.let {
                putExtra(EXTRA_LINGO_LATE_SUBTITLES, it.track.toBundle())
            }
        }

    /** Null when the player didn't say (it was killed, or the video never opened). */
    fun stoppedAt(answer: Intent?): Long? {
        val duration = answer?.getLongExtra("extra_duration", 0) ?: 0
        if (answer == null || duration <= 0) return null
        val position = answer.getLongExtra("extra_position", 0)
        val finished = answer.getStringExtra("end_by") == COMPLETED || position >= duration - NEAR_END_MS
        return if (finished) 0 else position
    }
}

/** Hook in parseIntentExtras: mpv opens the sound together with the picture. */
internal fun MPVActivity.addLingoSound(sound: String?) {
    // mpv splits this option at colons.
    if (sound != null) addOnloadOption("audio-files", sound.replace(":", "\\:"))
}
