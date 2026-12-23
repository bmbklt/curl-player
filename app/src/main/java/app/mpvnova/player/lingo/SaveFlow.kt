package app.mpvnova.player.lingo

import android.database.SQLException
import android.util.Log
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.MPVActivity
import app.mpvnova.player.R
import app.mpvnova.player.lingo.anki.AnkiDroidExporter
import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.anki.ExportResult
import app.mpvnova.player.lingo.cards.CurlCardsAccount
import app.mpvnova.player.lingo.cards.CurlCardsExporter
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.store.LearningStore
import app.mpvnova.player.lingo.store.LingoDb
import app.mpvnova.player.lingo.store.SaveOutcome
import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.subtitle.SubtitleTrackLine
import app.mpvnova.player.lingo.translate.LookupResult
import app.mpvnova.player.mpvGetPropertyString
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToLong

/**
 * Save: store the shown lookup on the device, then add it to AnkiDroid and, if connected, to
 * Curl Cards (the Telegram app). Asks once per session for AnkiDroid access; words a
 * destination couldn't take are sent on the next [exportPending] (run whenever the player
 * resumes, e.g. right after the permission dialog).
 */
internal class SaveFlow(
    private val activity: MPVActivity,
    private val db: Lazy<LingoDb>,
    private val settings: Lazy<LingoSettings>,
    /** Offers to install AnkiDroid (once per player session, see [onSaved]). */
    private val offerAnkiInstall: () -> Unit,
    /** Shows a short status under the shown lookup. */
    private val showNote: (CharSequence) -> Unit,
) {
    private val account by lazy { CurlCardsAccount(activity) }
    private val anki by lazy { AnkiDroidExporter(activity, settings.value) }

    /** AnkiDroid first: it is on the device, so its result shows at once. */
    private val store by lazy {
        LearningStore(db.value, listOf(anki, CurlCardsExporter(activity, settings.value, account)))
    }

    /** One thread: saves and exports run in order and never race each other. */
    private val worker: Lazy<ExecutorService> = lazy { Executors.newSingleThreadExecutor() }

    private var askedForPermission = false
    private var offeredInstall = false

    /** A card went to AnkiDroid while this player was open (main thread only). */
    private var addedToAnki = false

    fun save(result: LookupResult, line: SubtitleTrackLine) {
        val positionMs = line.startSec?.let { (it * MS_PER_SECOND).roundToLong() }
        val term = SavedTerm.from(result, mediaTitle(), positionMs, System.currentTimeMillis()) ?: return
        showNote(activity.getString(R.string.lingo_saving))
        worker.value.execute {
            val outcome = try {
                store.save(term) { soFar -> activity.runOnUiThread { showOutcome(soFar) } }
            } catch (e: SQLException) {
                Log.w(TAG, "saving \"${term.term}\" failed", e)
                activity.runOnUiThread { showNote(activity.getString(R.string.lingo_save_failed)) }
                return@execute
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "saved \"${term.term}\" (${term.selection}): $outcome")
            // The server answers again: send what waited for it.
            if (outcome.exports[Destination.CARDS] is ExportResult.Added) sendPending(setOf(Destination.CARDS))
        }
    }

    /** Sends words a destination couldn't take earlier. Cheap when there is nothing to do. */
    fun exportPending() {
        val ready = buildSet {
            if (settings.value.ankiEnabled && anki.isInstalled() && anki.hasPermission()) add(Destination.ANKI)
            if (account.connected) add(Destination.CARDS)
        }
        if (ready.isEmpty()) return
        worker.value.execute {
            val toAnki = sendPending(ready)[Destination.ANKI] ?: 0
            if (toAnki > 0) {
                activity.runOnUiThread {
                    addedToAnki = true
                    showNote(activity.getString(R.string.lingo_pending_exported, toAnki))
                }
            }
        }
    }

    private fun sendPending(destinations: Set<Destination>): Map<Destination, Int> {
        val sent = try {
            store.exportPending(destinations)
        } catch (e: SQLException) {
            Log.w(TAG, "exporting pending words failed", e)
            emptyMap()
        }
        if (BuildConfig.DEBUG) Log.d(TAG, "exported pending words: $sent")
        return sent
    }

    /** Leaving the player: let AnkiDroid sync the new cards if the setting asks for it. */
    fun syncIfWanted() {
        if (addedToAnki && settings.value.ankiEnabled && settings.value.ankiSyncOnExit) {
            AnkiDroidExporter.requestSync(activity.applicationContext)
        }
    }

    /** Lets running saves finish, then closes the database with [closeDb]. */
    fun onDestroy(closeDb: () -> Unit) {
        if (worker.isInitialized()) {
            worker.value.execute(closeDb)
            worker.value.shutdown()
        } else {
            closeDb()
        }
    }

    /** "Saved · added to Колодочка · Telegram ✓"; called again as each destination answers. */
    private fun showOutcome(outcome: SaveOutcome) {
        val telegram = if (account.connected) telegramText(outcome) else null
        val anki = ankiText(outcome.exports[Destination.ANKI], telegram != null)
        showNote(listOfNotNull(anki, telegram).joinToString(" · "))
    }

    private fun ankiText(export: ExportResult?, telegram: Boolean): String = when (export) {
        null -> activity.getString(R.string.lingo_already_saved_in_anki)
        is ExportResult.Added -> {
            addedToAnki = true
            activity.getString(R.string.lingo_saved_to_anki, export.deck)
        }
        is ExportResult.Disabled ->
            activity.getString(if (telegram) R.string.lingo_saved else R.string.lingo_saved_on_device)
        is ExportResult.NotInstalled -> {
            if (!offeredInstall) {
                offeredInstall = true
                offerAnkiInstall()
            }
            activity.getString(R.string.lingo_saved_no_ankidroid)
        }
        is ExportResult.NoPermission -> {
            requestAnkiPermission()
            activity.getString(R.string.lingo_saved_no_permission)
        }
        is ExportResult.Failed -> activity.getString(R.string.lingo_saved_anki_failed, export.reason)
        is ExportResult.Offline -> activity.getString(R.string.lingo_saved)
    }

    private fun telegramText(outcome: SaveOutcome): String {
        val export = outcome.exports[Destination.CARDS]
        return activity.getString(
            when {
                Destination.CARDS !in outcome.exports -> R.string.lingo_telegram_sending
                export == null || export is ExportResult.Added -> R.string.lingo_telegram_added
                export is ExportResult.NoPermission -> R.string.lingo_telegram_reconnect
                else -> R.string.lingo_telegram_later
            },
        )
    }

    private fun requestAnkiPermission() {
        if (askedForPermission) return
        askedForPermission = true
        activity.requestPermissions(arrayOf(AnkiDroidExporter.PERMISSION), REQUEST_ANKI_PERMISSION)
    }

    private fun mediaTitle(): String? =
        activity.currentVideoTitle?.takeIf { it.isNotBlank() } ?: mpvGetPropertyString("media-title")

    private companion object {
        const val TAG = "Lingo"
        const val MS_PER_SECOND = 1000.0

        /** Not handled by MPVActivity: the result arrives as onResume -> [exportPending]. */
        const val REQUEST_ANKI_PERMISSION = 0x4C49 // "LI"
    }
}
