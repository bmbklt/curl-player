package app.mpvnova.player.lingo.launch

/**
 * HTTP headers another app hands over with a link: `headers`, a String[] of name, value, name,
 * value… (MX Player's format, used by LampaX too). Some servers give the video only to the
 * browser the link was made for and answer HTTP 400 or 403 without its headers.
 */
internal object StreamHeaders {
    const val EXTRA = "headers"

    /** Every mpv option [mpvOptions] may set. */
    val OPTIONS = listOf("user-agent", "referrer", "http-header-fields")

    private const val MAX_HEADERS = 40
    private const val MAX_VALUE = 8_192

    /** Not for servers: DDD Player's own data, which launchers pack into the same list. */
    private const val PLAYER_DATA_PREFIX = "x-ddd-"

    /** These belong to the connection, which is mpv's business. */
    private val CONNECTION = setOf(
        "host", "range", "connection", "content-length", "transfer-encoding", "accept-encoding", "te", "upgrade",
    )
    private val NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")

    fun parse(flat: Array<String>?): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        flat.orEmpty().toList().chunked(2).filter { it.size == 2 }.forEach { (name, value) ->
            if (headers.size < MAX_HEADERS && isForServer(name) && isSafe(value)) headers[name] = value.trim()
        }
        return headers
    }

    fun flatten(headers: Map<String, String>): Array<String> =
        headers.flatMap { (name, value) -> listOf(name, value) }.toTypedArray()

    /** The headers as values of mpv's options; options that aren't needed are left out. */
    fun mpvOptions(headers: Map<String, String>): Map<String, String> {
        val options = LinkedHashMap<String, String>()
        val others = mutableListOf<String>()
        for ((name, value) in headers) {
            when (name.lowercase()) {
                "user-agent" -> options["user-agent"] = value
                "referer" -> options["referrer"] = value
                // mpv splits this list at commas; a backslash keeps one inside its value.
                else -> others += "$name: $value".replace(",", "\\,")
            }
        }
        if (others.isNotEmpty()) options["http-header-fields"] = others.joinToString(",")
        return options
    }

    private fun isForServer(name: String): Boolean {
        val lower = name.lowercase()
        return NAME.matches(name) && !lower.startsWith(PLAYER_DATA_PREFIX) && lower !in CONNECTION
    }

    private fun isSafe(value: String) =
        value.isNotBlank() && value.length <= MAX_VALUE && value.none { it.isISOControl() }
}
