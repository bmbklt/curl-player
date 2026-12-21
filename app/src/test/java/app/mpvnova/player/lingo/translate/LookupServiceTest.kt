package app.mpvnova.player.lingo.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class LookupServiceTest {
    private val direct = Executor { it.run() }
    private val pair = LanguagePair("en", "ru")

    private class FakeDictionary(private val entries: Map<String, DictionaryEntry>, var fail: Boolean = false) : Dictionary {
        override val id = "fake-dict"
        var calls = 0
        override fun lookup(term: String, pair: LanguagePair): DictionaryEntry? {
            calls++
            if (fail) throw TranslationUnavailableException("down")
            return entries[term]
        }
    }

    private class FakeTranslator(
        override val id: String,
        override val offline: Boolean,
        private val prefix: String,
        var fail: Boolean = false,
    ) : Translator {
        var calls = 0
        override fun translate(text: String, pair: LanguagePair): String {
            calls++
            if (fail) throw TranslationUnavailableException("down")
            return "$prefix:$text"
        }
    }

    private class MapCache : LookupCache {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    private val blewEntry = DictionaryEntry(
        term = "blew",
        translation = "взорвал",
        baseForm = "blow",
        senses = listOf(Sense("verb", listOf("дуть", "взрывать"))),
        provider = "fake-dict",
    )

    private fun run(service: LookupService, request: LookupRequest): List<LookupResult> {
        val updates = ArrayList<LookupResult>()
        service.lookup(request) { updates += it }
        return updates
    }

    private fun word(text: String, line: String = "Don't $text it now.") = LookupRequest(text, false, line, pair)

    @Test
    fun wordUsesDictionaryWithFormsAndLineUsesFirstTranslator() {
        val google = FakeTranslator("google", offline = false, prefix = "G")
        val service = LookupService(listOf(FakeDictionary(mapOf("blew" to blewEntry))), listOf(google), null, direct, direct)
        val last = run(service, word("blew")).last()
        assertEquals(LookupState.DONE, last.entryState)
        assertEquals(blewEntry, last.entry)
        assertEquals(listOf("blow", "blew", "blown"), last.forms)
        assertEquals("G:Don't blew it now.", last.lineTranslation)
        assertEquals(LookupState.DONE, last.lineState)
        assertEquals(1, google.calls)
    }

    @Test
    fun emptySelectionTranslatesOnlyTheLine() {
        val dictionary = FakeDictionary(mapOf("blew" to blewEntry))
        val google = FakeTranslator("google", offline = false, prefix = "G")
        val service = LookupService(listOf(dictionary), listOf(google), null, direct, direct)
        val request = LookupRequest("", false, "She blew it.", pair)
        val updates = run(service, request)
        assertEquals(LookupState.SKIPPED, updates.first().entryState)
        val last = updates.last()
        assertNull(last.entry)
        assertEquals(LookupState.SKIPPED, last.entryState)
        assertEquals("G:She blew it.", last.lineTranslation)
        assertEquals(0, dictionary.calls)
        assertEquals(1, google.calls)
    }

    @Test
    fun firstUpdateIsLoading() {
        val service = LookupService(emptyList(), emptyList(), null, Executor { }, direct)
        val first = run(service, word("blow")).single()
        assertEquals(LookupState.LOADING, first.entryState)
        assertEquals(LookupState.LOADING, first.lineState)
    }

    @Test
    fun fallsBackToOfflineTranslatorWhenOnlineFails() {
        val dictionary = FakeDictionary(emptyMap(), fail = true)
        val google = FakeTranslator("google", offline = false, prefix = "G", fail = true)
        val mlKit = FakeTranslator("mlkit", offline = true, prefix = "M")
        val service = LookupService(listOf(dictionary), listOf(google, mlKit), null, direct, direct)
        val last = run(service, word("blew")).last()
        assertEquals(LookupState.FALLBACK, last.entryState)
        assertEquals("M:blew", last.entry?.translation)
        assertEquals("mlkit", last.entry?.provider)
        assertEquals("offline forms come from the built-in list", listOf("blow", "blew", "blown"), last.forms)
        assertEquals(LookupState.FALLBACK, last.lineState)
        assertEquals("mlkit", last.lineProvider)
    }

    @Test
    fun phraseSkipsDictionaryAndHasNoForms() {
        val dictionary = FakeDictionary(mapOf("get away with" to blewEntry))
        val google = FakeTranslator("google", offline = false, prefix = "G")
        val service = LookupService(listOf(dictionary), listOf(google), null, direct, direct)
        val last = run(service, LookupRequest("get away with", true, "You get away with it.", pair)).last()
        assertEquals(0, dictionary.calls)
        assertEquals("G:get away with", last.entry?.translation)
        assertNull(last.forms)
        assertEquals(LookupState.DONE, last.entryState)
    }

    @Test
    fun everythingFailingIsReported() {
        val service = LookupService(
            listOf(FakeDictionary(emptyMap(), fail = true)),
            listOf(FakeTranslator("google", false, "G", fail = true)),
            null, direct, direct,
        )
        val last = run(service, word("blow")).last()
        assertEquals(LookupState.FAILED, last.entryState)
        assertEquals(LookupState.FAILED, last.lineState)
    }

    @Test
    fun cachesOnlineResultsButNotOfflineOnes() {
        val cache = MapCache()
        val dictionary = FakeDictionary(mapOf("blew" to blewEntry))
        val google = FakeTranslator("google", offline = false, prefix = "G")
        val service = LookupService(listOf(dictionary), listOf(google), cache, direct, direct)
        run(service, word("blew"))
        run(service, word("Blew", line = "DON'T BLEW IT NOW."))
        assertEquals("second lookup is served from the cache (case-insensitive)", 1, dictionary.calls)
        assertEquals(1, google.calls)

        val offlineCache = MapCache()
        val mlKit = FakeTranslator("mlkit", offline = true, prefix = "M")
        val offlineService = LookupService(emptyList(), listOf(mlKit), offlineCache, direct, direct)
        run(offlineService, word("blow"))
        assertTrue(offlineCache.map.isEmpty())
    }

    @Test
    fun cancelledLookupDeliversNothingMore() {
        val pending = ArrayList<Runnable>()
        val service = LookupService(
            listOf(FakeDictionary(mapOf("blew" to blewEntry))),
            listOf(FakeTranslator("google", false, "G")),
            null, Executor { pending += it }, direct,
        )
        val updates = ArrayList<LookupResult>()
        val job = service.lookup(word("blew")) { updates += it }
        job.cancel()
        pending.forEach { it.run() }
        assertEquals("only the initial loading state", 1, updates.size)
    }
}
