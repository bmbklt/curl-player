package app.mpvnova.player.lingo.anki

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Pronunciation recordings for new Anki cards. Runs on a background thread, once per saved
 * word (never while browsing), and keeps the files so a retry doesn't download again.
 *
 * English single words: WooordHunt's US and UK recordings (both when it has both). Anything
 * else, or when it has neither: Google Translate's voice in the term's language.
 */
class PronunciationAudio(private val directory: File) {

    /** A downloaded recording; [label] ("US", "UK") tells accents apart on the card. */
    data class Recording(val label: String?, val file: File)

    /** One source to try: where from, the card label, and the local file name. */
    data class Source(val url: String, val label: String?, val fileName: String)

    /** Recordings of [term] in [language]; empty if no source had one. */
    fun fetch(term: String, language: String): List<Recording> {
        val text = term.trim()
        if (text.isEmpty()) return emptyList()
        directory.mkdirs()
        val (accents, fallback) = sources(text, language)
        val recordings = accents.mapNotNull(::get)
        return recordings.ifEmpty { listOfNotNull(get(fallback)) }
    }

    private fun get(source: Source): Recording? {
        val file = File(directory, source.fileName)
        val ready = file.length() > MIN_BYTES || download(source.url, file) != null
        return if (ready) Recording(source.label, file) else null
    }

    private fun download(url: String, target: File): File? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val type = connection.contentType.orEmpty()
            val isAudio = connection.responseCode == HttpURLConnection.HTTP_OK && type.startsWith("audio/")
            if (!isAudio) return@runCatching null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.size !in MIN_BYTES..MAX_BYTES) return@runCatching null
            target.writeBytes(bytes)
            target
        } finally {
            connection.disconnect()
        }
    }.onFailure { if (it is IOException) Log.w(TAG, "audio download failed: ${it.message}") }.getOrNull()

    companion object {
        /** Recordings kept in the app's cache, shared by every card destination. */
        fun cached(context: Context) = PronunciationAudio(File(context.cacheDir, "lingo_audio"))

        private const val TAG = "Lingo"
        private const val USER_AGENT = "Mozilla/5.0"
        private const val TIMEOUT_MS = 8_000
        private const val MIN_BYTES = 1_000L
        private const val MAX_BYTES = 1_000_000L
        private const val MAX_GOOGLE_CHARS = 200
        private const val MAX_FILE_STEM = 60
        private const val WOOORDHUNT_SOUNDS = "https://wooordhunt.ru/data/sound/sow"
        private val englishWord = Regex("""[a-z]+(?:['-][a-z]+)*""")

        /** WooordHunt's accents for an English word (may be none), and Google's voice as the fallback. */
        fun sources(term: String, language: String): Pair<List<Source>, Source> {
            val lower = term.trim().lowercase(Locale.ROOT)
            val stem = fileName(term, language).removeSuffix(".mp3")
            val accents = if (language == "en" && englishWord.matches(lower)) {
                listOf("us" to "US", "uk" to "UK").map { (path, label) ->
                    Source("$WOOORDHUNT_SOUNDS/$path/${Uri.encode(lower)}.mp3", label, "${stem}_$path.mp3")
                }
            } else {
                emptyList()
            }
            val google = Uri.parse("https://translate.google.com/translate_tts").buildUpon()
                .appendQueryParameter("ie", "UTF-8")
                .appendQueryParameter("client", "tw-ob")
                .appendQueryParameter("tl", language)
                .appendQueryParameter("q", term.trim().take(MAX_GOOGLE_CHARS))
                .build().toString()
            return accents to Source(google, null, "$stem.mp3")
        }

        /** Stable, file-system-safe name: "lingo_en_get_away_with.mp3". */
        fun fileName(term: String, language: String): String {
            val stem = term.trim().lowercase(Locale.ROOT)
                .replace(Regex("""[^\p{L}\p{N}]+"""), "_").trim('_').take(MAX_FILE_STEM).ifEmpty { "term" }
            return "lingo_${language}_$stem.mp3"
        }
    }
}
