package app.mpvnova.player.lingo.translate.providers

import app.mpvnova.player.lingo.translate.Dictionary
import app.mpvnova.player.lingo.translate.DictionaryEntry
import app.mpvnova.player.lingo.translate.LanguagePair
import app.mpvnova.player.lingo.translate.Sense
import app.mpvnova.player.lingo.translate.TranslationUnavailableException
import app.mpvnova.player.lingo.translate.Translator
import app.mpvnova.player.lingo.translate.optStringOrNull
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Translate through the free endpoint used by Google's own web widget
 * (translate.googleapis.com, client=gtx). No key needed.
 *
 * Not an official API: Google may rate-limit or change it at any time. Callers treat
 * every failure as "unavailable" and fall back to another provider.
 */
class GoogleWebTranslator(
    private val fetch: (String) -> String = ::httpGet,
) : Dictionary, Translator {

    override val id = "google"
    override val offline = false

    override fun lookup(term: String, pair: LanguagePair): DictionaryEntry? =
        GoogleWebResponse.parseEntry(term, request(term, pair, dictionary = true))

    override fun translate(text: String, pair: LanguagePair): String =
        GoogleWebResponse.parseTranslation(request(text, pair, dictionary = false))
            ?: throw TranslationUnavailableException("Google returned no translation")

    private fun request(text: String, pair: LanguagePair, dictionary: Boolean): String {
        val q = URLEncoder.encode(text, "UTF-8")
        val extra = if (dictionary) "&dt=bd&dt=rm" else ""
        val url = "$ENDPOINT?client=gtx&sl=${pair.source ?: "auto"}&tl=${pair.target}&dt=t$extra&dj=1&q=$q"
        return try {
            fetch(url)
        } catch (e: IOException) {
            throw TranslationUnavailableException("Google request failed: ${e.message}", e)
        }
    }

    companion object {
        private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
        private const val USER_AGENT = "Mozilla/5.0"
        private const val TIMEOUT_MS = 6_000
        private const val HTTP_OK = 200

        private fun httpGet(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/json")
                // The endpoint redirects Android's default "Dalvik/…" agent to a block page.
                connection.setRequestProperty("User-Agent", USER_AGENT)
                val code = connection.responseCode
                if (code != HTTP_OK) throw IOException("HTTP $code")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}

/** Parses the endpoint's `dj=1` JSON. Kept separate so it can be tested without a network. */
object GoogleWebResponse {

    fun parseTranslation(json: String): String? = try {
        val sentences = JSONObject(json).optJSONArray("sentences") ?: return null
        buildString {
            for (i in 0 until sentences.length()) {
                sentences.optJSONObject(i)?.optStringOrNull("trans")?.let(::append)
            }
        }.trim().takeIf { it.isNotEmpty() }
    } catch (e: JSONException) {
        throw TranslationUnavailableException("Unexpected Google response", e)
    }

    fun parseEntry(term: String, json: String): DictionaryEntry? = try {
        val root = JSONObject(json)
        val translation = parseTranslation(json)
        var pronunciation: String? = null
        root.optJSONArray("sentences")?.let { sentences ->
            for (i in 0 until sentences.length()) {
                sentences.optJSONObject(i)?.optStringOrNull("src_translit")?.let { pronunciation = it }
            }
        }
        var baseForm: String? = null
        val senses = ArrayList<Sense>()
        root.optJSONArray("dict")?.let { dict ->
            for (i in 0 until dict.length()) {
                val item = dict.optJSONObject(i)
                val terms = item?.optJSONArray("terms") ?: continue
                val list = (0 until terms.length()).mapNotNull { terms.optString(it).takeIf(String::isNotBlank) }
                if (list.isNotEmpty()) senses += Sense(item.optString("pos"), list)
                if (baseForm == null) baseForm = item.optStringOrNull("base_form")
            }
        }
        if (translation == null && senses.isEmpty()) {
            null
        } else {
            DictionaryEntry(
                term = term,
                translation = translation,
                baseForm = baseForm
                    ?.trim { !it.isLetterOrDigit() } // Google sometimes adds punctuation: "Sorry!"
                    ?.takeUnless { it.isEmpty() || it.equals(term, ignoreCase = true) },
                pronunciation = pronunciation,
                senses = senses,
                provider = "google",
            )
        }
    } catch (e: JSONException) {
        throw TranslationUnavailableException("Unexpected Google response", e)
    }
}
