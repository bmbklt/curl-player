package app.mpvnova.player.lingo.youtube

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The network side of NewPipe Extractor. No cookies and no account: YouTube sees an anonymous visitor. */
internal object YouTubeHttp : Downloader() {
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    private const val TIMEOUT_MS = 15_000
    private const val TOO_MANY_REQUESTS = 429

    override fun execute(request: Request): Response {
        val connection = URL(request.url()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = request.httpMethod()
            connection.setRequestProperty("User-Agent", USER_AGENT)
            for ((name, values) in request.headers()) {
                connection.setRequestProperty(name, values.firstOrNull())
                values.drop(1).forEach { connection.addRequestProperty(name, it) }
            }
            request.dataToSend()?.let { data ->
                connection.doOutput = true
                connection.outputStream.use { it.write(data) }
            }
            val code = connection.responseCode
            if (code == TOO_MANY_REQUESTS) throw ReCaptchaException("Too many requests", request.url())
            val failed = code >= HttpURLConnection.HTTP_BAD_REQUEST
            val stream = if (failed) connection.errorStream else connection.inputStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) }
            val headers = connection.headerFields.filterKeys { it != null }
            return Response(code, connection.responseMessage, headers, body, connection.url.toString())
        } finally {
            connection.disconnect()
        }
    }

    /** A page as text; anything but success is an error. */
    fun text(url: String): String {
        val response = get(url)
        if (response.responseCode() != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${response.responseCode()}")
        return response.responseBody()
    }
}
