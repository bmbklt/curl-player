package app.mpvnova.player.lingo.transcribe

import app.mpvnova.player.lingo.translate.LanguagePair

/**
 * Rewrites a dictionary pronunciation in the learner's own alphabet, the way bilingual
 * dictionaries do ("hello" [хэло́у] for Russian speakers). One per language pair; pairs
 * without one keep the dictionary's own transcription.
 */
fun interface Transcriber {
    /** The pronunciation in the target alphabet, or null if it can't be read. */
    fun transcribe(pronunciation: String): String?
}

object Transcribers {
    private val byPair: Map<Pair<String, String>, Transcriber> = mapOf(
        ("en" to "ru") to EnglishRespellingToRussian,
    )

    fun forPair(pair: LanguagePair): Transcriber? = pair.source?.let { byPair[it to pair.target] }

    /** [pronunciation] in the learner's alphabet when a transcriber exists for [pair], else null. */
    fun native(pronunciation: String?, pair: LanguagePair): String? =
        pronunciation?.let { forPair(pair)?.transcribe(it) }
}
