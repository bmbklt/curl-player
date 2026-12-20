package app.mpvnova.player.lingo.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BreakIteratorTokenizerTest {
    private val tokenizer = BreakIteratorTokenizer()

    private fun words(text: String, language: String? = "en") =
        tokenizer.tokenize(text, language).filter { it.selectable }.map { it.text }

    @Test
    fun splitsWordsAndSkipsPunctuation() {
        assertEquals(
            listOf("Without", "death", "there", "is", "no", "life"),
            words("Without death, there is no life."),
        )
    }

    @Test
    fun keepsApostropheWordsTogether() {
        assertEquals(listOf("I", "don't", "know"), words("I don't know."))
        assertEquals(listOf("I’m", "fine"), words("I’m fine"))
        assertEquals(listOf("l'homme", "est", "là"), words("l'homme est là", "fr"))
    }

    @Test
    fun dialogueDashesAreNotWords() {
        assertEquals(listOf("You're", "so", "slow", "Shut", "up"), words("-You're so slow. -Shut up."))
    }

    @Test
    fun soundDescriptionsAreNotSelectable() {
        assertEquals(listOf("You're", "so", "slow"), words("-[ Laughs ] You're so slow."))
        assertEquals(listOf("Watch", "out"), words("(door creaks) Watch out"))
        assertEquals(emptyList<String>(), words("[ Engine revs ]"))
    }

    @Test
    fun numbersAndSymbolsAreNotWords() {
        assertEquals(emptyList<String>(), words("♪♪"))
        assertEquals(listOf("at"), words("at 10:30"))
    }

    @Test
    fun hyphenatedWordsStayTogether() {
        assertEquals(listOf("a", "well-known", "mother-in-law"), words("a well-known mother-in-law"))
        assertEquals(listOf("wait", "what"), words("wait - what"))
    }

    @Test
    fun worksForOtherScriptsAndUnknownLanguage() {
        assertEquals(listOf("Берегись", "кто-то", "едет"), words("Берегись, кто-то едет", "ru"))
        assertEquals(listOf("¿Dónde", "estás").map { it.trimStart('¿') }, words("¿Dónde estás?", "es"))
        assertEquals(listOf("hello", "there"), words("hello there", null))
    }

    @Test
    fun offsetsPointIntoTheLine() {
        val text = "Get away with it"
        for (token in tokenizer.tokenize(text, "en")) {
            assertEquals(token.text, text.substring(token.start, token.end))
        }
        assertTrue(tokenizer.tokenize("", "en").isEmpty())
    }
}
