package app.mpvnova.player.lingo.subtitle

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.EditText
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Finds the international title of a film or series that a video app named in another script
 * ("Друзья" -> "Friends"), because subtitle sites list films under that title.
 *
 * Asks Wikidata, which needs no key and knows titles in every language. Only the title is sent,
 * and only an exact title match counts: a wrong film is worse than an untranslated title.
 */
class OriginalTitle(private val fetch: (String) -> String = ::httpGet) {

    /** The international title, or null when [title] needs none or no certain match exists. */
    fun find(title: String, episode: Boolean): String? {
        val names = names(title)
        if (names.none(::isForeign)) return null
        // "Название / Title": the app already gave us the original.
        names.firstOrNull { !isForeign(it) && it.any(Char::isLetter) }?.let { return it }
        return names.take(MAX_NAMES).firstNotNullOfOrNull { search(it, episode) }
    }

    private fun search(name: String, episode: Boolean): String? {
        val kind = if (episode) SERIES else FILM
        val query = "inlabel:\"${name.replace('"', ' ').replace('\\', ' ')}\" $HAS_IMDB_ID $NOT_OTHER $kind"
        val found = JSONObject(fetch("$API&action=query&list=search&srsort=incoming_links_desc" +
            "&srprop=&srlimit=$MAX_CANDIDATES&srsearch=${URLEncoder.encode(query, "UTF-8")}"))
            .optJSONObject("query")?.optJSONArray("search") ?: return null
        val ids = (0 until found.length()).map { found.getJSONObject(it).getString("title") }
        if (ids.isEmpty()) return null
        val entities = JSONObject(fetch("$API&action=wbgetentities&props=labels%7Caliases" +
            "&ids=${ids.joinToString("%7C")}")).optJSONObject("entities") ?: return null
        // Search order is by popularity, so of two films with the same name the better known wins.
        val candidates = ids.mapNotNull(entities::optJSONObject)
        val wanted = normalized(name)
        val match = candidates.firstOrNull { wanted in labels(it) } ?: candidates.firstOrNull { wanted in aliases(it) }
        val labels = match?.optJSONObject("labels") ?: return null
        return INTERNATIONAL.map { labels.optJSONObject(it)?.optString("value").orEmpty() }
            .firstOrNull(String::isNotBlank)?.takeUnless(::isForeign)
    }

    private fun labels(entity: JSONObject): Set<String> {
        val labels = entity.optJSONObject("labels") ?: return emptySet()
        return labels.keys().asSequence().map { normalized(labels.getJSONObject(it).getString("value")) }.toSet()
    }

    private fun aliases(entity: JSONObject): Set<String> {
        val aliases = entity.optJSONObject("aliases") ?: return emptySet()
        return aliases.keys().asSequence().map(aliases::getJSONArray).flatMap { list ->
            (0 until list.length()).asSequence().map { normalized(list.getJSONObject(it).getString("value")) }
        }.toSet()
    }

    companion object {
        private const val TAG = "LingoTitle"
        private const val API = "https://www.wikidata.org/w/api.php?format=json&formatversion=2"
        // P345 IMDb id; P21 people and characters; P400 games; P4908 single episodes.
        private const val HAS_IMDB_ID = "haswbstatement:P345"
        private const val NOT_OTHER = "-haswbstatement:P21 -haswbstatement:P400 -haswbstatement:P4908"
        // P1113 number of episodes; P2437 number of seasons; P449 broadcaster.
        private const val SERIES = "haswbstatement:P1113|P2437|P449"
        private const val FILM = "-haswbstatement:P1113 -haswbstatement:P2437"
        // "mul" is Wikidata's label for names that are the same in many languages.
        private val INTERNATIONAL = listOf("en", "mul")
        private const val MAX_CANDIDATES = 15
        private const val MAX_NAMES = 2
        private const val TIMEOUT_MS = 6_000
        private const val HTTP_OK = 200
        private val nameSeparator = Regex("""\s+[/|]\s+""")
        private val trailingNote = Regex("""\s*[(\[][^)\]]*[)\]]\s*$""")
        private val notText = Regex("""[^\p{L}\p{N}]+""")
        // Not \p{IsLatin}: the JVM takes it, Android's regex engine doesn't.
        private val latin = Regex("""\p{script=Latin}+""")
        private val accents = Regex("""\p{Mn}+""")
        private val cache = ConcurrentHashMap<Pair<String, Boolean>, String>()

        /** True when most letters of [title] aren't Latin. */
        fun isForeign(title: String): Boolean {
            val letters = title.filter(Char::isLetter)
            return letters.replace(latin, "").length * 2 > letters.length
        }

        /** "Клэйфейс / Глиноликий (2026)" -> both names, without the note in brackets. */
        internal fun names(title: String): List<String> = title.split(nameSeparator)
            .map { part -> part.replace(trailingNote, "").trim().ifEmpty { part.trim() } }
            .filter { it.isNotEmpty() }.distinct()

        internal fun normalized(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKD).replace(accents, "").lowercase()
                .replace(notText, " ").trim()

        /** Replaces a foreign title in [field] once the original is known, unless the user has edited it. */
        fun fill(field: EditText, episode: Boolean) {
            val given = field.text.toString()
            if (names(given).none(::isForeign)) return
            val key = given to episode
            cache[key]?.let { field.setText(it); return }
            val main = Handler(Looper.getMainLooper())
            thread(name = "LingoTitle", isDaemon = true) {
                val original = lookup(given, episode) ?: return@thread
                cache[key] = original
                main.post { if (field.text.toString() == given) field.setText(original) }
            }
        }

        private fun lookup(title: String, episode: Boolean): String? = try {
            OriginalTitle().find(title, episode)
        } catch (e: IOException) {
            Log.w(TAG, "Title lookup failed: ${e.message}")
            null
        } catch (e: JSONException) {
            Log.w(TAG, "Title lookup gave an unexpected answer: ${e.message}")
            null
        }

        private fun httpGet(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                // Wikimedia asks every client to say what it is.
                connection.setRequestProperty("User-Agent", "AndroidVideoPlayer/1.0 (subtitle search)")
                val code = connection.responseCode
                if (code != HTTP_OK) throw IOException("HTTP $code")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
