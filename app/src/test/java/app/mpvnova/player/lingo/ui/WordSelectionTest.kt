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
}
