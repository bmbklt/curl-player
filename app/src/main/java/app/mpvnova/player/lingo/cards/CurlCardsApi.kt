package app.mpvnova.player.lingo.cards

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Why a Curl Cards request failed. */
class CurlCardsException(val kind: Kind, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Kind {
        /** No answer from Curl Cards itself (no network, server down): try again later. */
        OFFLINE,

        /** This device was disconnected in the bot, or its owner isn't allowed any more. */
        UNAUTHORIZED,

        /** The server understood the request and refused it. */
        REJECTED,
    }
}

/** An MP3 for a card; [label] ("US", "UK") tells accents apart. */
data class CardAudio(val label: String?, val file: File)

/**
 * The Curl Cards server's player API (cards/server in this repo). Blocking, throws
 * [CurlCardsException]. [token] is null only while pairing.
 */
class CurlCardsApi(private val baseUrl: String, private val token: String? = null) {

    data class Pairing(val code: String, val secret: String, val bot: String)

    sealed interface PairingStatus {
        data object Waiting : PairingStatus
        data object Expired : PairingStatus
        data class Linked(val token: String) : PairingStatus
    }

    fun startPairing(deviceName: String): Pairing = parsed {
        val answer = postJson("/api/player/pair", JSONObject().put("device", deviceName))
        Pairing(answer.getString("code"), answer.getString("secret"), answer.getString("bot"))
    }

    fun pairingStatus(secret: String): PairingStatus = parsed {
        val answer = postJson("/api/player/pair/status", JSONObject().put("secret", secret))
        when (answer.getString("status")) {
            "linked" -> PairingStatus.Linked(answer.getString("token"))
            "waiting" -> PairingStatus.Waiting
            else -> PairingStatus.Expired
        }
    }

    /** Throws UNAUTHORIZED if this device is no longer connected. */
    fun checkConnection() {
        request("GET", "/api/player/me")
    }

    fun disconnect() {
        request("DELETE", "/api/player/me")
    }

    /** Adds a card (or finds the one that exists) and returns its id. */
    fun addCard(card: JSONObject, audio: List<CardAudio>): Long = parsed {
        val boundary = "curl-${UUID.randomUUID()}"
        val body = ByteArrayOutputStream().apply {
            fun text(value: String) = write(value.toByteArray())
            text("--$boundary\r\nContent-Disposition: form-data; name=\"card\"\r\n\r\n$card\r\n")
            audio.forEach { (label, file) ->
                val name = "${label ?: "audio"}.mp3"
                text("--$boundary\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"$name\"\r\n")
                text("Content-Type: audio/mpeg\r\n\r\n")
                write(file.readBytes())
                text("\r\n")
            }
            text("--$boundary--\r\n")
        }
        request("POST", "/api/player/cards", "multipart/form-data; boundary=$boundary", body.toByteArray())
            .getLong("id")
    }

    private fun postJson(path: String, json: JSONObject): JSONObject =
        request("POST", path, "application/json", json.toString().toByteArray())

    private fun request(
        method: String,
        path: String,
        contentType: String? = null,
        body: ByteArray? = null,
    ): JSONObject = try {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            // The token must never follow a redirect to another host.
            connection.instanceFollowRedirects = false
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val failed = status >= HttpURLConnection.HTTP_BAD_REQUEST
            val stream = if (failed) connection.errorStream else connection.inputStream
            answer(status, stream?.use { it.readBytes().decodeToString() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    } catch (e: CurlCardsException) {
        throw e
    } catch (e: IOException) {
        throw CurlCardsException(CurlCardsException.Kind.OFFLINE, e.message ?: e.javaClass.simpleName, e)
    }

    /**
     * Curl Cards always answers in JSON. Anything else comes from something in between (the
     * reverse proxy while the server is down, a hotel's login page) and counts as offline.
     */
    private fun answer(status: Int, text: String): JSONObject {
        val json = try {
            JSONObject(text)
        } catch (_: JSONException) {
            null
        }
        val kind = when {
            json != null && status in SUCCESS -> return json
            status == HttpURLConnection.HTTP_ENTITY_TOO_LARGE -> CurlCardsException.Kind.REJECTED
            json == null -> CurlCardsException.Kind.OFFLINE
            status == HttpURLConnection.HTTP_UNAUTHORIZED -> CurlCardsException.Kind.UNAUTHORIZED
            status == HttpURLConnection.HTTP_BAD_REQUEST -> CurlCardsException.Kind.REJECTED
            else -> CurlCardsException.Kind.OFFLINE
        }
        throw CurlCardsException(kind, json?.optString("error")?.takeIf { it.isNotEmpty() } ?: "HTTP $status")
    }

    private inline fun <T> parsed(read: () -> T): T = try {
        read()
    } catch (e: JSONException) {
        throw CurlCardsException(CurlCardsException.Kind.OFFLINE, "unexpected answer: ${e.message}", e)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 15_000
        private val SUCCESS = 200..299

        /**
         * A typed server address as a base URL: "cards.example.org/" -> "https://cards.example.org".
         * Null if it is empty or unencrypted ([allowHttp]: debug builds may use a test server).
         */
        fun baseUrl(typed: String, allowHttp: Boolean = false): String? {
            val address = typed.trim().trimEnd('/')
            val url = if ("://" in address) address else "https://$address"
            val scheme = url.substringBefore("://").lowercase()
            val host = url.substringAfter("://")
            val valid = host.isNotEmpty() && host.none { it.isWhitespace() }
            return url.takeIf { valid && (scheme == "https" || (allowHttp && scheme == "http")) }
        }
    }
}
