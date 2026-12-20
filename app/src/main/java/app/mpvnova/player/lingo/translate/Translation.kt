package app.mpvnova.player.lingo.translate

import org.json.JSONArray
import org.json.JSONObject

/** Source and target language as ISO 639-1/2 codes. A null source means "detect it". */
data class LanguagePair(val source: String?, val target: String) {
    /** Stable text form for cache keys, e.g. "en>ru" or "auto>ru". */
    val key: String get() = "${source ?: "auto"}>$target"
}

/** One part of speech with its translations, most common first. */
data class Sense(val partOfSpeech: String, val terms: List<String>)

/** What a dictionary knows about a word. Providers fill what they can. */
data class DictionaryEntry(
    val term: String,
    /** Main translation of the term itself. */
    val translation: String? = null,
    /** Dictionary form if [term] is inflected ("blew" -> "blow"), else null. */
    val baseForm: String? = null,
    /** Pronunciation hint as the provider gives it (respelling or IPA). */
    val pronunciation: String? = null,
    val senses: List<Sense> = emptyList(),
    /** Provider id, e.g. "google" or "mlkit". */
    val provider: String,
) {
    fun toJson(): String = JSONObject().apply {
        put("term", term)
        putOpt("translation", translation)
        putOpt("baseForm", baseForm)
        putOpt("pronunciation", pronunciation)
        put("provider", provider)
        put("senses", sensesToJson(senses))
    }.toString()

    companion object {
        fun fromJson(json: String): DictionaryEntry {
            val o = JSONObject(json)
            return DictionaryEntry(
                term = o.getString("term"),
                translation = o.optStringOrNull("translation"),
                baseForm = o.optStringOrNull("baseForm"),
                pronunciation = o.optStringOrNull("pronunciation"),
                senses = sensesFromJson(o.optJSONArray("senses")),
                provider = o.getString("provider"),
            )
        }
    }
}

/** Word -> dictionary entry. Called on a background thread; may block on the network. */
interface Dictionary {
    val id: String

    /** Returns null if the word is unknown; throws [TranslationUnavailableException] if the provider failed. */
    fun lookup(term: String, pair: LanguagePair): DictionaryEntry?
}

/** Text (word, phrase or whole line) -> translated text. Called on a background thread. */
interface Translator {
    val id: String

    /** Whether it works without internet (used to label fallback results). */
    val offline: Boolean

    /** Throws [TranslationUnavailableException] if it can't translate right now. */
    fun translate(text: String, pair: LanguagePair): String
}

class TranslationUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun sensesToJson(senses: List<Sense>): JSONArray = JSONArray().apply {
    senses.forEach { sense -> put(JSONObject().put("pos", sense.partOfSpeech).put("terms", JSONArray(sense.terms))) }
}

internal fun sensesFromJson(array: JSONArray?): List<Sense> = if (array == null) {
    emptyList()
} else {
    (0 until array.length()).map { i ->
        val s = array.getJSONObject(i)
        val terms = s.getJSONArray("terms")
        Sense(s.getString("pos"), (0 until terms.length()).map(terms::getString))
    }
}

internal fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) getString(name).takeIf { it.isNotEmpty() } else null
