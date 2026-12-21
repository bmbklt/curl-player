package app.mpvnova.player.lingo.anki

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import app.mpvnova.player.R
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.preferences.SettingsChoiceItem
import app.mpvnova.player.preferences.showSettingsChoiceDialog

/**
 * Offered when a word should go to AnkiDroid but AnkiDroid isn't installed: open its
 * store page, or stop adding words to Anki. Saved words stay in the app either way and
 * are sent once AnkiDroid is there.
 */
internal object AnkiInstallPrompt {

    private const val MARKET_URL = "market://details?id=${AnkiDroidExporter.PACKAGE}"
    private const val PLAY_URL = "https://play.google.com/store/apps/details?id=${AnkiDroidExporter.PACKAGE}"
    private const val RELEASES_URL = "https://github.com/ankidroid/Anki-Android/releases"

    /** [onAnkiTurnedOff] runs after the user picked "Don't add words to Anki". */
    fun show(context: Context, settings: LingoSettings, onAnkiTurnedOff: () -> Unit = {}) {
        val tv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val message = context.getString(
            if (tv) R.string.lingo_anki_install_message_tv else R.string.lingo_anki_install_message,
            RELEASES_URL,
        )
        val items = listOf(
            SettingsChoiceItem(
                title = context.getString(R.string.lingo_anki_install_store),
                detail = context.getString(R.string.lingo_anki_install_store_detail),
            ) { openStore(context) },
            SettingsChoiceItem(
                title = context.getString(R.string.lingo_anki_install_turn_off),
                detail = context.getString(R.string.lingo_anki_install_turn_off_detail),
            ) {
                settings.turnOffAnki()
                onAnkiTurnedOff()
            },
        )
        context.showSettingsChoiceDialog(
            title = context.getString(R.string.lingo_anki_install_title),
            items = items,
            message = message,
        )
    }

    private fun openStore(context: Context) {
        if (view(context, MARKET_URL) || view(context, PLAY_URL)) return
        Toast.makeText(context, RELEASES_URL, Toast.LENGTH_LONG).show()
    }

    private fun view(context: Context, url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
