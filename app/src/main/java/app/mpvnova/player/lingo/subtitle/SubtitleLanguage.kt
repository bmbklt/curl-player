package app.mpvnova.player.lingo.subtitle

import java.util.Locale

/**
 * Turns subtitle track metadata into a language code usable by translators.
 *
 * Output is a lowercase ISO 639-1 code ("en", "fr", "ru") when one exists, otherwise the
 * ISO 639-2/T code ("fil"), or null when the language is unknown. Region/script subtags
 * are dropped: "pt-BR" -> "pt", "zh-Hant" -> "zh".
 */
object SubtitleLanguage {
    private const val ISO_639_1_LENGTH = 2
    private const val ISO_639_2_LENGTH = 3

    private val unknownTags = setOf("und", "unk", "mis", "mul", "zxx", "unknown", "none", "n/a")

    /** ISO 639-2/B (bibliographic) codes that differ from 639-2/T, which Java's Locale uses. */
    private val bibliographicToTerminology = mapOf(
        "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho",
        "cze" to "ces", "dut" to "nld", "fre" to "fra", "geo" to "kat", "ger" to "deu",
        "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
        "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
    )

    /** Legacy codes Android/Java may still return; translators expect the modern ones. */
    private val legacyToModern = mapOf("iw" to "he", "in" to "id", "ji" to "yi")

    private val iso3ToIso1: Map<String, String> by lazy {
        Locale.getISOLanguages().mapNotNull { code ->
            runCatching { Locale(code).isO3Language to modern(code) }.getOrNull()
        }.filter { it.first.isNotEmpty() }.toMap()
    }

    /** Lowercase language names (English and native) -> code, for guessing from track titles. */
    private val namesToCode: Map<String, String> by lazy {
        val names = HashMap<String, String>()
        for (code in Locale.getISOLanguages()) {
            val locale = Locale(code)
            val modernCode = modern(code)
            for (name in listOf(locale.getDisplayLanguage(Locale.ENGLISH), locale.getDisplayLanguage(locale))) {
                val key = name.lowercase(Locale.ROOT)
                // A name that equals the code itself means "no display name known".
                if (key.length > ISO_639_2_LENGTH && key != code) names.putIfAbsent(key, modernCode)
            }
        }
        names
    }

    private val wordSplitter = Regex("""[^\p{L}]+""")

    /** Normalizes an mpv/Matroska/Jellyfin language tag; null if absent or unknown. */
    fun normalize(tag: String?): String? {
        val value = tag?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-')
        if (value.isNullOrEmpty() || value in unknownTags) return null
        val primary = value.substringBefore('-')
        if (!primary.all { it in 'a'..'z' }) return null
        return when (primary.length) {
            ISO_639_1_LENGTH -> modern(primary)
            ISO_639_2_LENGTH -> {
                val terminology = bibliographicToTerminology[primary] ?: primary
                iso3ToIso1[terminology] ?: terminology.takeUnless { it in unknownTags }
            }
            else -> null
        }
    }

    /**
     * Guesses the language from a track title such as "English (SDH)", "Русский",
     * "Forced - French" or "eng". Only full language names and 3-letter codes count,
     * because 2-letter words ("it", "in", "no") are too ambiguous in titles.
     */
    fun guessFromTitle(title: String?): String? {
        if (title.isNullOrBlank()) return null
        val words = title.lowercase(Locale.ROOT).split(wordSplitter).filter { it.isNotEmpty() }
        for (word in words) {
            namesToCode[word]?.let { return it }
            if (word.length != ISO_639_2_LENGTH) continue
            normalize(word)?.takeIf { it.length == ISO_639_1_LENGTH }?.let { return it }
        }
        return null
    }

    /** Language from the tag if present, otherwise guessed from the title. */
    fun resolve(tag: String?, title: String?): String? = normalize(tag) ?: guessFromTitle(title)

    private fun modern(code: String): String = legacyToModern[code] ?: code
}
