package app.mpvnova.player.lingo.transcribe

/**
 * Google's English pronunciation respelling (the American dictionary style: "həˈlō",
 * "ˈfigyər", "THiNGk", "ˈmeZHər") in Russian letters, as Russian learners' dictionaries
 * write it: "хэло́у", "фи́гьер", "синк", "мэ́жэр".
 *
 * An approximation by design: Russian has no "th", no long/short vowel pairs and no "w".
 * The stressed vowel gets an acute accent when the word has more than one syllable.
 * Returns null for input it doesn't recognise rather than guessing.
 */
object EnglishRespellingToRussian : Transcriber {
    private const val STRESS = 'ˈ'
    private const val SECONDARY_STRESS = 'ˌ'
    private const val ACUTE = '\u0301'
    private const val RUSSIAN_VOWELS = "аеёиоуыэюя"
    private val NG_BEFORE = setOf("k", "g")

    private class Sound(val text: String, val russian: String, val vowel: Boolean = false)

    /** Longest spellings first, so "o͞o" wins over "o" and "ər" over "ə". */
    private val sounds: List<Sound> = listOf(
        // Vowels and diphthongs.
        Sound("o͞o", "у", true), Sound("o͝o", "у", true), Sound("ou", "ау", true), Sound("oi", "ой", true),
        Sound("ər", "эр", true), Sound("ā", "эй", true), Sound("ä", "а", true), Sound("ē", "и", true),
        Sound("ī", "ай", true), Sound("ō", "оу", true), Sound("ô", "о", true), Sound("ə", "э", true),
        Sound("a", "э", true), Sound("e", "э", true), Sound("i", "и", true), Sound("o", "о", true),
        Sound("u", "у", true),
        // Consonants: Google writes the two-letter sounds in capitals.
        Sound("T͟H", "з"), Sound("TH", "с"), Sound("CH", "ч"), Sound("SH", "ш"), Sound("ZH", "ж"),
        Sound("NG", "нг"), Sound("b", "б"), Sound("d", "д"), Sound("f", "ф"), Sound("g", "г"),
        Sound("h", "х"), Sound("j", "дж"), Sound("k", "к"), Sound("l", "л"), Sound("m", "м"),
        Sound("n", "н"), Sound("p", "п"), Sound("r", "р"), Sound("s", "с"), Sound("t", "т"),
        Sound("v", "в"), Sound("w", "у"), Sound("x", "кс"), Sound("y", "й"), Sound("z", "з"),
    )

    /** "y" before these vowels merges into one Russian letter: "yo͞o" -> "ю", "yə" -> "е". */
    private val iotated = mapOf(
        "o͞o" to "ю", "o͝o" to "ю", "a" to "я", "ä" to "я", "e" to "е", "ə" to "е", "ər" to "ер",
    )

    private class Token(val sound: Sound, val stressedSyllable: Boolean)

    override fun transcribe(pronunciation: String): String? {
        val words = pronunciation.trim().trim('[', ']', '/', '|').trim()
            .split(' ', '-').filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        return words.map { word -> word(word) ?: return null }.joinToString(" ")
    }

    private class WordInfo(val vowelCount: Int, val hasStressMark: Boolean)

    /** Russian letters for one or two tokens, whether they carry the stress, and how many were used. */
    private class Piece(val text: String, val stressed: Boolean, val consumed: Int)

    private fun word(text: String): String? {
        val tokens = tokenize(text) ?: return null
        val info = WordInfo(tokens.count { it.sound.vowel }, text.contains(STRESS))
        val out = StringBuilder()
        var accentPlaced = false
        var index = 0
        while (index < tokens.size) {
            val piece = piece(tokens, index, out, info)
            val accent = piece.stressed && !accentPlaced && info.vowelCount > 1
            out.append(if (accent) accentFirstVowel(piece.text) else piece.text)
            accentPlaced = accentPlaced || accent
            index += piece.consumed
        }
        return out.toString()
    }

    private fun piece(tokens: List<Token>, index: Int, out: StringBuilder, info: WordInfo): Piece {
        val token = tokens[index]
        val sound = token.sound
        val next = tokens.getOrNull(index + 1)
        if (sound.text == "y" && next != null && next.sound.vowel) {
            iotated[next.sound.text]?.let { merged ->
                val afterConsonant = out.isNotEmpty() && out.last().lowercaseChar() !in RUSSIAN_VOWELS
                return Piece((if (afterConsonant) "ь" else "") + merged, isStressed(next, info), 2)
            }
        }
        val stressed = isStressed(token, info)
        val text = when {
            sound.text == "ə" && stressed -> "а"
            // "think", "finger": the "ng" sound before k/g is just "н" in Russian spelling.
            sound.text == "NG" && next?.sound?.text in NG_BEFORE -> "н"
            sound.text == "ər" && stressed && info.vowelCount == 1 -> "ёр"
            else -> sound.russian
        }
        return Piece(text, stressed, 1)
    }

    // Without a stress mark a one-syllable word is stressed; longer ones get no accent.
    private fun isStressed(token: Token, info: WordInfo): Boolean =
        token.sound.vowel && (token.stressedSyllable || (!info.hasStressMark && info.vowelCount == 1))

    /** Splits a respelled word into sounds, marking those of the stressed syllable. */
    private fun tokenize(text: String): List<Token>? {
        val tokens = ArrayList<Token>()
        var inStressed = false
        var stressedVowelSeen = false
        var position = 0
        while (position < text.length) {
            val char = text[position]
            when {
                char == STRESS -> {
                    inStressed = true
                    stressedVowelSeen = false
                    position++
                }
                char == SECONDARY_STRESS || char == '\'' || char == '.' -> {
                    inStressed = false
                    position++
                }
                else -> {
                    val sound = sounds.firstOrNull { text.startsWith(it.text, position) } ?: return null
                    // The stressed syllable ends after its vowel and the consonants before the next vowel.
                    if (inStressed && stressedVowelSeen && sound.vowel) inStressed = false
                    tokens.add(Token(sound, inStressed && sound.vowel))
                    if (inStressed && sound.vowel) stressedVowelSeen = true
                    position += sound.text.length
                }
            }
        }
        return tokens.takeIf { it.isNotEmpty() }
    }

    private fun accentFirstVowel(piece: String): String {
        val at = piece.indexOfFirst { it in RUSSIAN_VOWELS && it != 'ё' }
        return if (at < 0) piece else piece.substring(0, at + 1) + ACUTE + piece.substring(at + 1)
    }
}
