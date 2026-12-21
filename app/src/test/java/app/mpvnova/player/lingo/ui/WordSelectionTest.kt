package app.mpvnova.player.lingo.ui

import app.mpvnova.player.lingo.text.BreakIteratorTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSelectionTest {
    private fun selection(text: String) = WordSelection(text, BreakIteratorTokenizer().tokenize(text, "en"))

    @Test
    fun startsOnFirstWordAndMovesBetweenWords() {
        val s = selection("-[ Laughs ] You're so slow.")
        assertEquals("You're", s.selectedText)
        assertTrue(s.next())
        assertEquals("so", s.selectedText)
        assertTrue(s.next())
        assertEquals("slow", s.selectedText)
        assertFalse(s.next())
        assertEquals("slow", s.selectedText)
        assertTrue(s.previous())
        assertTrue(s.previous())
        assertFalse(s.previous())
        assertEquals("You're", s.selectedText)
    }

    @Test
    fun extendsToPhraseKeepingTextBetweenWords() {
        val s = selection("You can't get away with it, mate.")
        s.next()
        s.next()
        assertEquals("get", s.selectedText)
        assertTrue(s.extend())
        assertTrue(s.extend())
        assertEquals("get away with", s.selectedText)
        assertTrue(s.isPhrase)
        assertTrue(s.extend())
        assertTrue(s.extend())
        assertEquals("get away with it, mate", s.selectedText)
        assertFalse(s.extend())
        assertTrue(s.shrink())
        assertEquals("get away with it", s.selectedText)
    }

    @Test
    fun movingCollapsesPhrase() {
        val s = selection("get away with it")
        s.extend()
        s.extend()
        assertTrue(s.next())
        assertEquals("it", s.selectedText)
        assertFalse(s.isPhrase)

        val t = selection("get away with it")
        t.next()
        t.extend()
        assertTrue(t.previous())
        assertEquals("get", t.selectedText)
    }

    @Test
    fun phraseAcrossLinesUsesSpace() {
        val s = selection("-What?\n-Quick, Abbie!")
        assertTrue(s.extend())
        assertEquals("What? -Quick", s.selectedText)
    }

    @Test
    fun shrinkStopsAtOneWord() {
        val s = selection("one two")
        assertFalse(s.shrink())
        assertEquals("one", s.selectedText)
    }

    @Test
    fun emptyWhenNothingSelectable() {
        val s = selection("[ Engine revs ]")
        assertTrue(s.isEmpty)
        assertEquals("", s.selectedText)
        assertFalse(s.next())
        assertFalse(s.extend())
    }

    @Test
    fun touchStartsEmptyAndPicksTheWordUnderTheFinger() {
        val text = "You can't get away with it."
        val s = selection(text)
        s.clear()
        assertFalse(s.hasSelection)
        assertEquals("", s.selectedText)
        // Inside "away", on the space after "get" (nearest word), and past the end.
        assertTrue(s.select(s.wordAt(text.indexOf("way"))!!))
        assertEquals("away", s.selectedText)
        assertTrue(s.select(s.wordAt(text.indexOf(" away"))!!))
        assertEquals("get", s.selectedText)
        assertTrue(s.select(s.wordAt(text.length)!!))
        assertEquals("it", s.selectedText)
        assertFalse(s.isPhrase)
    }

    @Test
    fun dragSelectsEveryWordBetweenInEitherDirection() {
        val text = "You can't get away with it."
        val s = selection(text)
        s.clear()
        val get = s.wordAt(text.indexOf("get"))!!
        val with = s.wordAt(text.indexOf("with"))!!
        assertTrue(s.select(with, get))
        assertEquals("get away with", s.selectedText)
        assertTrue(s.isPhrase)
        assertFalse(s.select(get, with))
    }

    @Test
    fun keysAfterClearStartFromTheFirstWord() {
        val s = selection("Hold on, mate.")
        s.clear()
        assertFalse(s.shrink())
        assertTrue(s.next())
        assertEquals("Hold", s.selectedText)
        assertTrue(s.next())
        assertEquals("on", s.selectedText)
    }

    @Test
    fun wordAtIsNullWithoutWords() {
        assertEquals(null, selection("[ Laughs ]").wordAt(0))
    }

    @Test
    fun knowsWhenTheSelectionStartsASentence() {
        val text = "-Hello?\n-Hi, it's Rachel. Are you OK? [ Laughs ] We'll see, Mark."
        val s = selection(text)
        s.clear()
        fun startsAt(word: String): Boolean {
            s.select(s.wordAt(text.indexOf(word))!!)
            return s.startsSentence
        }
        assertTrue(startsAt("Hello"))
        assertTrue(startsAt("Hi"))
        assertFalse(startsAt("Rachel"))
        assertTrue(startsAt("Are"))
        assertTrue(startsAt("We'll"))
        assertFalse(startsAt("Mark"))
    }

    @Test
    fun nothingSelectedDoesNotStartASentence() {
        val s = selection("Hold on.")
        s.clear()
        assertFalse(s.startsSentence)
    }
}
