package app.mpvnova.player.lingo.cards

import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.translate.Sense
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

class CurlCardsApiTest {
    private lateinit var server: HttpServer
    private lateinit var api: CurlCardsApi
    private var status = 200
    private var answer = "{}"
    private var location: String? = null
    private val requests = ArrayList<Triple<String, String?, String>>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            requests += Triple(
                "${exchange.requestMethod} ${exchange.requestURI}",
                exchange.requestHeaders.getFirst("Authorization"),
                exchange.requestBody.readBytes().decodeToString(),
            )
            location?.let { exchange.responseHeaders.add("Location", it) }
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        api = CurlCardsApi("http://localhost:${server.address.port}", "secret-token")
    }

    @After
    fun stop() = server.stop(0)

    private fun kindOf(action: () -> Unit): CurlCardsException.Kind? = try {
        action()
        null
    } catch (e: CurlCardsException) {
        e.kind
    }

    @Test
    fun cardGoesOutAsMultipartWithItsAudio() {
        status = 201
        answer = """{"id":7,"created":true}"""
        val mp3 = File.createTempFile("curl", ".mp3").apply { writeText("ID3us"); deleteOnExit() }
        assertEquals(7L, api.addCard(JSONObject().put("term", "дуть"), listOf(CardAudio("US", mp3), CardAudio(null, mp3))))
        val (line, authorization, body) = requests.single()
        assertEquals("POST /api/player/cards", line)
        assertEquals("Bearer secret-token", authorization)
        assertTrue(body.contains("name=\"card\"\r\n\r\n{\"term\":\"дуть\"}\r\n"))
        assertTrue(body.contains("filename=\"US.mp3\""))
        assertTrue(body.contains("filename=\"audio.mp3\"\r\nContent-Type: audio/mpeg\r\n\r\nID3us\r\n"))
    }

    @Test
    fun pairingAnswers() {
        answer = """{"code":"012345","secret":"s","bot":"b","expiresInSec":600}"""
        assertEquals(CurlCardsApi.Pairing("012345", "s", "b"), api.startPairing("TV"))
        answer = """{"status":"waiting"}"""
        assertEquals(CurlCardsApi.PairingStatus.Waiting, api.pairingStatus("s"))
        answer = """{"status":"linked","token":"t"}"""
        assertEquals(CurlCardsApi.PairingStatus.Linked("t"), api.pairingStatus("s"))
        answer = """{"status":"expired"}"""
        assertEquals(CurlCardsApi.PairingStatus.Expired, api.pairingStatus("s"))
    }

    @Test
    fun onlyCurlCardsItselfCanRefuse() {
        status = 401
        answer = """{"error":"unauthorized"}"""
        assertEquals(CurlCardsException.Kind.UNAUTHORIZED, kindOf { api.checkConnection() })
        answer = "401 from some proxy"
        assertEquals(CurlCardsException.Kind.OFFLINE, kindOf { api.checkConnection() })
        status = 404
        answer = "404 page not found"
        assertEquals("Traefik while the server is down", CurlCardsException.Kind.OFFLINE, kindOf { api.checkConnection() })
        status = 400
        answer = """{"error":"term is missing"}"""
        assertEquals(CurlCardsException.Kind.REJECTED, kindOf { api.addCard(JSONObject(), emptyList()) })
        status = 500
        answer = """{"error":"server_error"}"""
        assertEquals(CurlCardsException.Kind.OFFLINE, kindOf { api.checkConnection() })
        server.stop(0)
        assertEquals(CurlCardsException.Kind.OFFLINE, kindOf { api.checkConnection() })
    }

    @Test
    fun redirectsAreNotFollowed() {
        status = 302
        location = "http://localhost:${server.address.port}/elsewhere"
        answer = "moved"
        assertEquals(CurlCardsException.Kind.OFFLINE, kindOf { api.checkConnection() })
        assertEquals(1, requests.size)
    }

    @Test
    fun serverAddresses() {
        assertEquals("https://cards.example.org", CurlCardsApi.baseUrl(" cards.example.org/ "))
        assertEquals("https://cards.example.org", CurlCardsApi.baseUrl("https://cards.example.org"))
        assertNull(CurlCardsApi.baseUrl("http://cards.example.org"))
        assertEquals("http://10.0.2.2:8080", CurlCardsApi.baseUrl("http://10.0.2.2:8080", allowHttp = true))
        assertNull(CurlCardsApi.baseUrl("  "))
        assertNull(CurlCardsApi.baseUrl("ftp://x"))
    }

    @Test
    fun cardJsonCarriesTheWordAndItsContext() {
        val json = CurlCardsExporter.cardJson(
            SavedTerm(
                sourceLanguage = "en", targetLanguage = "ru", term = "blow", selection = "blew", translation = "дуть",
                senses = listOf(Sense("глагол", listOf("дуть", "взрывать"))), forms = listOf("blow", "blew", "blown"),
                pronunciation = "blō", sentence = "He blew it.", mediaTitle = "Друзья · S1 E1", mediaPositionMs = 5,
                createdAt = 9,
            ),
        )
        assertEquals("взрывать", json.getJSONArray("senses").getJSONObject(0).getJSONArray("terms").getString(1))
        assertEquals("блоу", json.getString("transcription"))
        assertEquals("Друзья", json.getString("mediaShow"))
        assertEquals("S01E01", json.getString("mediaEpisode"))
        assertEquals(9L, json.getLong("savedAt"))
        assertFalse(json.has("sentenceTranslation"))
    }
}
