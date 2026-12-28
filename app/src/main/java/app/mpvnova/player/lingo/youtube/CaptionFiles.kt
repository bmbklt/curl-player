package app.mpvnova.player.lingo.youtube

import android.content.Context
import android.os.Bundle
import android.util.Log
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.File
import java.io.IOException

/** A video's captions: where YouTube has them ([url] works for a few hours) and where they are kept. */
internal data class CaptionTrack(val url: String, val file: File, val name: String, val automatic: Boolean) {

    fun toBundle() = Bundle().apply {
        putString(URL, url)
        putString(FILE, file.path)
        putString(NAME, name)
        putBoolean(AUTOMATIC, automatic)
    }

    companion object {
        private const val URL = "url"
        private const val FILE = "file"
        private const val NAME = "name"
        private const val AUTOMATIC = "automatic"

        fun of(bundle: Bundle): CaptionTrack? {
            val url = bundle.getString(URL) ?: return null
            val file = bundle.getString(FILE) ?: return null
            return CaptionTrack(url, File(file), bundle.getString(NAME).orEmpty(), bundle.getBoolean(AUTOMATIC))
        }
    }
}

/** Downloads captions once and keeps them for good, within YouTube's limit. */
internal class CaptionFiles(private val folder: File, private val pause: CaptionPause) {

    fun file(name: String) = File(folder, name)

    /** Uses the network and blocks. */
    fun load(track: CaptionTrack): SubtitleResult {
        if (track.file.length() > 0) return SubtitleResult.Ready(track.file, track.name)
        val wait = pause.remainingMs()
        if (wait > 0) return SubtitleResult.Later(track, wait)
        return try {
            download(track)
            pause.worked()
            SubtitleResult.Ready(track.file, track.name)
        } catch (e: ReCaptchaException) {
            pause.refused()
            Log.w(TAG, "subtitles refused, next try in ${pause.remainingMs()} ms: ${e.message}")
            SubtitleResult.Later(track, pause.remainingMs())
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // The video is worth watching without them, whatever went wrong.
            Log.w(TAG, "subtitles failed: $e")
            SubtitleResult.Later(track, waitMs = 0)
        }
    }

    private fun download(track: CaptionTrack) {
        val srt = Captions.toSrt(YouTubeHttp.text(track.url), track.automatic)
        if (srt.isEmpty()) throw IOException("Empty subtitles")
        folder.mkdirs()
        val temporary = file("${track.file.name}.tmp")
        temporary.writeText(srt)
        if (!temporary.renameTo(track.file)) throw IOException("Can't save ${track.file.name}")
    }

    companion object {
        private const val TAG = "LingoYouTube"

        fun of(context: Context) =
            CaptionFiles(File(context.filesDir, "youtube-subtitles"), CaptionPause.of(context))
    }
}
