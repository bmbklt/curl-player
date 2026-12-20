package app.mpvnova.player.lingo.morph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishFormsTest {
    @Test
    fun formsOfIrregularVerbs() {
        assertEquals(listOf("blow", "blew", "blown"), EnglishForms.formsOf("blow"))
        assertEquals(listOf("be", "was / were", "been"), EnglishForms.formsOf("be"))
        assertEquals(listOf("get", "got", "got / gotten"), EnglishForms.formsOf("Get"))
    }

    @Test
    fun regularVerbsAndOtherWordsHaveNoForms() {
        assertNull(EnglishForms.formsOf("walk"))
        assertNull(EnglishForms.formsOf("table"))
    }

    @Test
    fun findsBaseOfIrregularForms() {
        assertEquals("blow", EnglishForms.baseOf("blew"))
        assertEquals("blow", EnglishForms.baseOf("Blown"))
        assertEquals("be", EnglishForms.baseOf("were"))
        assertEquals("burn", EnglishForms.baseOf("burnt"))
        assertEquals("leave", EnglishForms.baseOf("left"))
    }

    @Test
    fun baseVerbsStayThemselves() {
        assertNull(EnglishForms.baseOf("blow"))
        assertNull("'saw' is also a verb of its own", EnglishForms.baseOf("saw"))
        assertNull(EnglishForms.baseOf("walked"))
    }

    @Test
    fun onlyEnglishHasFormsForNow() {
        assertEquals(EnglishForms, WordForms.forLanguage("en"))
        assertNull(WordForms.forLanguage("fr"))
    }
}
