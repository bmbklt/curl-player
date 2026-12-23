package app.mpvnova.player.lingo.cards

import android.content.Context

/**
 * This device's connection to Curl Cards. The token belongs to the server it came from, so both
 * are kept together, apart from the settings the user edits.
 */
class CurlCardsAccount(context: Context) {
    data class Connection(val url: String, val token: String, val bot: String)

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    val connection: Connection?
        get() {
            val url = prefs.getString(KEY_URL, null)
            val token = prefs.getString(KEY_TOKEN, null)
            val bot = prefs.getString(KEY_BOT, null).orEmpty()
            return if (url == null || token == null) null else Connection(url, token, bot)
        }

    val connected: Boolean get() = connection != null

    fun connect(connection: Connection) {
        prefs.edit()
            .putString(KEY_URL, connection.url)
            .putString(KEY_TOKEN, connection.token)
            .putString(KEY_BOT, connection.bot)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val FILE = "lingo_cards"
        const val KEY_URL = "url"
        const val KEY_TOKEN = "token"
        const val KEY_BOT = "bot"
    }
}
