package app.mpvnova.player.lingo.update

import app.mpvnova.player.preferences.LATEST_RELEASE_URL
import app.mpvnova.player.preferences.choosePreferredApk
import app.mpvnova.player.preferences.isRemoteNewer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The updater with Curl Player's versions and release files (app/lingo.gradle, curl-player-release.yml). */
class CurlPlayerUpdateTest {
    private val files = listOf(
        "SHA256SUMS.txt", "curl-player-arm64-v8a.apk", "curl-player-armeabi-v7a.apk", "curl-player-universal.apk",
    )

    private fun choose(vararg abis: String) = choosePreferredApk(files, abis.toList(), 28) { it }

    @Test
    fun `each device gets its own file`() {
        assertEquals("curl-player-armeabi-v7a.apk", choose("armeabi-v7a", "armeabi")) // Mi Box S
        assertEquals("curl-player-arm64-v8a.apk", choose("arm64-v8a", "armeabi-v7a"))
        assertEquals("curl-player-universal.apk", choose("x86_64"))
        assertNull(choose("mips"))
    }

    @Test
    fun `upstream's files are never offered`() {
        assertNull(choosePreferredApk(listOf("app-default-arm64-v8a-release.apk"), listOf("arm64-v8a"), 34) { it })
    }

    @Test
    fun `only a higher version is an update`() {
        assertTrue(isRemoteNewer("v1.0.1", "1.0.0"))
        assertTrue(isRemoteNewer("v1.10.0", "1.9.9"))
        assertFalse(isRemoteNewer("v1.0.0", "1.0.0"))
        assertFalse(isRemoteNewer("v1.0.0", "1.1.0"))
    }

    @Test
    fun `releases come from the fork`() {
        assertEquals("https://api.github.com/repos/bmbklt/curl-player/releases/latest", LATEST_RELEASE_URL)
    }
}
