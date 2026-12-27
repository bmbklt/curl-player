package app.mpvnova.player.lingo.cast

import android.content.Context
import java.security.MessageDigest
import java.util.UUID

/**
 * Who may play what where, in its own preferences file:
 *  - on the phone: its secret token and the TV used last;
 *  - on the TV: the phones the viewer allowed (only a hash of each token, and the phone's name).
 */
internal class CastPairings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Identifies this phone to TVs; made up once. */
    val token: String
        get() = prefs.getString(KEY_TOKEN, null) ?: newToken().also { prefs.edit().putString(KEY_TOKEN, it).apply() }

    var lastTarget: CastTarget?
        get() = prefs.getString(KEY_LAST_HOST, null)?.let { CastTarget(prefs.getString(KEY_LAST_NAME, null) ?: it, it) }
        set(value) = prefs.edit().putString(KEY_LAST_HOST, value?.host).putString(KEY_LAST_NAME, value?.name).apply()

    val allowedPhones: Int get() = prefs.all.keys.count { it.startsWith(PHONE) }

    fun isAllowed(token: String): Boolean = prefs.contains(PHONE + hash(token))

    fun allow(token: String, name: String) = prefs.edit().putString(PHONE + hash(token), name).apply()

    fun forgetPhones() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PHONE) }.forEach(edit::remove)
        edit.apply()
    }

    private fun newToken() = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "")

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val FILE = "lingo_cast"
        const val KEY_TOKEN = "own_token"
        const val KEY_LAST_HOST = "last_host"
        const val KEY_LAST_NAME = "last_name"
        const val PHONE = "phone_"
    }
}
