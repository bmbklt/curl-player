package app.mpvnova.player.lingo.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/** Answers are shortened recordings from Wikidata. */
class OriginalTitleTest {
    private val asked = mutableListOf<String>()

    private fun finder(search: String, entities: String = "{}") = OriginalTitle { url ->
        asked += URLDecoder.decode(url, "UTF-8")
        if ("list=search" in url) search else entities
    }

    private fun ids(vararg ids: String) =
        """{"query":{"search":[${ids.joinToString(",") { """{"ns":0,"title":"$it"}""" }}]}}"""

    private fun entity(id: String, labels: Map<String, String>, alias: String? = null): String {
        val names = labels.entries.joinToString(",") { """"${it.key}":{"language":"${it.key}","value":"${it.value}"}""" }
        val aliases = alias?.let { """"ru":[{"language":"ru","value":"$it"}]""" }.orEmpty()
        return """"$id":{"id":"$id","labels":{$names},"aliases":{$aliases}}"""
    }

    private fun entities(vararg entities: String) = """{"entities":{${entities.joinToString(",")}},"success":1}"""

    @Test
    fun seriesIsFoundAmongLongerNames() {
        val title = finder(ids("Q207627", "Q79784"), entities(
            entity("Q207627", mapOf("ru" to "Счастливые лесные друзья", "en" to "Happy Tree Friends")),
            entity("Q79784", mapOf("ru" to "Друзья", "en" to "Friends")),
        )).find("Друзья", episode = true)
        assertEquals("Friends", title)
        assertTrue("haswbstatement:P1113|P2437|P449" in asked[0])
    }

    @Test
    fun filmWithOnlyASharedLabel() {
        val title = finder(ids("Q109228991"), entities(
            entity("Q109228991", mapOf("ru" to "Дюна: Часть вторая", "mul" to "Dune: Part Two"), alias = "Дюна 2"),
        ))
        assertEquals("Dune: Part Two", title.find("Дюна. Часть вторая", episode = false))
        assertEquals("Dune: Part Two", title.find("Дюна 2", episode = false))
        assertTrue("-haswbstatement:P1113" in asked[0])
    }

    @Test
    fun exactTitleBeatsAMoreFamousAlias() {
        val title = finder(ids("Q1", "Q2"), entities(
            entity("Q1", mapOf("ru" to "Робин Гуд: Начало", "en" to "Robin Hood"), alias = "Начало"),
            entity("Q2", mapOf("ru" to "Начало", "en" to "Inception")),
        )).find("Начало", episode = false)
        assertEquals("Inception", title)
    }

    @Test
    fun uncertainMatchKeepsTheTitle() {
        val other = entities(entity("Q166262", mapOf("ru" to "Бэтмен: Начало", "mul" to "Batman Begins")))
        assertNull(finder(ids("Q166262"), other).find("Начало", episode = false))
        assertNull(finder(ids()).find("Начало", episode = false))
        assertNull(finder("""{"error":{"code":"x"}}""").find("Начало", episode = false))
    }

    @Test
    fun secondNameIsTriedToo() {
        val answers = OriginalTitle { url ->
            val query = URLDecoder.decode(url, "UTF-8")
            when {
                "Глиноликий" in query -> ids("Q5")
                "list=search" in query -> ids()
                else -> entities(entity("Q5", mapOf("ru" to "Глиноликий", "en" to "Clayface")))
            }
        }
        assertEquals("Clayface", answers.find("Клэйфейс / Глиноликий (2026)", episode = false))
    }

    @Test
    fun originalGivenByTheAppNeedsNoRequest() {
        assertEquals("Harry Potter", finder(ids()).find("Гарри Поттер / Harry Potter", episode = true))
        assertNull(finder(ids()).find("Friends", episode = true))
        assertNull(finder(ids()).find("Amélie", episode = false))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun anyScriptCounts() {
        assertTrue(OriginalTitle.isForeign("千と千尋の神隠し"))
        assertTrue(OriginalTitle.isForeign("Шрэк 2"))
        assertFalse(OriginalTitle.isForeign("1917"))
        assertFalse(OriginalTitle.isForeign(""))
        assertEquals(OriginalTitle.normalized("Ёлки — 3"), OriginalTitle.normalized("елки 3"))
    }
}
