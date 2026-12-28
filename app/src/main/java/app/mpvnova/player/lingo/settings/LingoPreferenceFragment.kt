package app.mpvnova.player.lingo.settings

import android.database.SQLException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import app.mpvnova.player.BuildConfig
import app.mpvnova.player.R
import app.mpvnova.player.lingo.anki.AnkiDroidExporter
import app.mpvnova.player.lingo.anki.AnkiInstallPrompt
import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.cards.CurlCardsAccount
import app.mpvnova.player.lingo.cards.CurlCardsApi
import app.mpvnova.player.lingo.cards.CurlCardsException
import app.mpvnova.player.lingo.cards.CurlCardsExporter
import app.mpvnova.player.lingo.cards.CurlCardsPairingDialog
import app.mpvnova.player.lingo.cast.CastPairings
import app.mpvnova.player.lingo.cast.CastReceiver
import app.mpvnova.player.lingo.store.LearningStore
import app.mpvnova.player.lingo.store.LingoDb
import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.lingo.translate.providers.OfflineTranslation
import app.mpvnova.player.preferences.SettingsChoiceItem
import app.mpvnova.player.preferences.StyledPreferenceFragment
import app.mpvnova.player.preferences.showSettingsChoiceDialog
import app.mpvnova.player.preferences.showSettingsConfirmationDialog
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Settings → Language learning. Upstream's styled preference screen, stored in Lingo's own
 * preferences file, plus the Curl Cards (Telegram) connection and actions on saved words
 * (list/delete, send waiting ones, clear cache).
 */
class LingoPreferenceFragment : StyledPreferenceFragment(R.xml.pref_lingo) {

    private val settings by lazy { LingoSettings(requireContext()) }
    private val db by lazy { LingoDb(requireContext()) }
    private val account by lazy { CurlCardsAccount(requireContext()) }
    private val pairings by lazy { CastPairings(requireContext()) }
    private val io: ExecutorService = Executors.newSingleThreadExecutor()

    private val requestAnkiPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) exportPending()
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferencesName = LingoSettings.FILE
        super.onCreatePreferences(savedInstanceState, rootKey)
    }

    override fun onPreferencesLoaded() {
        findPreference<Preference>(LingoSettings.KEY_OFFLINE_FALLBACK)?.isVisible = OfflineTranslation.IS_AVAILABLE
        languageList(LingoSettings.KEY_TARGET_LANGUAGE)
        languageList(LingoSettings.KEY_FALLBACK_SOURCE)?.summaryProvider =
            Preference.SummaryProvider<ListPreference> { getString(R.string.lingo_pref_source_summary, it.entry) }
        findPreference<EditTextPreference>(LingoSettings.KEY_ANKI_DECK)?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> {
                getString(R.string.lingo_pref_anki_deck_summary, settings.ankiDeck)
            }
        findPreference<EditTextPreference>(LingoSettings.KEY_CARDS_URL)?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> {
                settings.cardsUrl.ifEmpty { getString(R.string.lingo_pref_cards_url_empty) }
            }
        onClick(KEY_CARDS_CONNECT) { if (account.connected) confirmDisconnect() else connectCards() }
        onClick(KEY_ANKI_OPEN) {
            if (!AnkiDroidExporter.open(requireContext())) offerAnkiInstall()
        }
        onClick(KEY_SAVED_WORDS) { showSavedWords() }
        onClick(KEY_EXPORT_PENDING) { exportPending() }
        onClick(KEY_CLEAR_CACHE) { confirmClearCache() }
        findPreference<TwoStatePreference>(LingoSettings.KEY_RECEIVE_STREAMS)?.apply {
            isChecked = settings.receiveStreams
            setOnPreferenceClickListener { // after the new state is saved
                CastReceiver.update(requireContext())
                true
            }
        }
        onClick(KEY_FORGET_PHONES) {
            pairings.forgetPhones()
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Last task on the database thread, after any query still running.
        io.execute { db.close() }
        io.shutdown()
    }

    private fun languageList(key: String): ListPreference? = findPreference<ListPreference>(key)?.apply {
        val locale = Locale.getDefault()
        entries = LingoSettings.LANGUAGES.map { code ->
            Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        }.toTypedArray()
        entryValues = LingoSettings.LANGUAGES.toTypedArray()
    }

    private fun onClick(key: String, action: () -> Unit) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener {
            action()
            true
        }
    }

    /** Counts and AnkiDroid state in the summaries; queried off the main thread. */
    private fun refresh() {
        findPreference<Preference>(KEY_FORGET_PHONES)?.apply {
            val phones = pairings.allowedPhones
            isEnabled = phones > 0
            summary = getString(R.string.lingo_pref_forget_phones_summary, phones)
        }
        val installed = AnkiDroidExporter.isInstalled(requireContext())
        findPreference<Preference>(KEY_ANKI_OPEN)?.summary =
            if (installed) null else getString(R.string.lingo_pref_anki_not_installed)
        background(
            work = { Counts(db.countSaved(), Destination.entries.associateWith(db::countPending), db.countCached()) },
        ) { (saved, pending, cached) ->
            findPreference<Preference>(KEY_SAVED_WORDS)?.summary = if (saved == 0L) {
                getString(R.string.lingo_pref_saved_words_empty)
            } else {
                getString(R.string.lingo_pref_saved_words_summary, saved, pending[Destination.ANKI])
            }
            findPreference<Preference>(KEY_CLEAR_CACHE)?.summary =
                getString(R.string.lingo_pref_clear_cache_summary, cached)
            showCardsState(pending[Destination.CARDS] ?: 0)
        }
    }

    private data class Counts(val saved: Long, val pending: Map<Destination, Long>, val cached: Long)

    /** Shows what is known at once, then asks the server whether the connection still works. */
    private fun showCardsState(pending: Long) {
        val connect = findPreference<Preference>(KEY_CARDS_CONNECT) ?: return
        val connection = account.connection
        findPreference<Preference>(LingoSettings.KEY_CARDS_URL)?.isEnabled = connection == null
        if (connection == null) {
            connect.setTitle(R.string.lingo_cards_connect_title)
            connect.setSummary(R.string.lingo_pref_cards_not_connected)
            return
        }
        connect.title = getString(R.string.lingo_pref_cards_connected, connection.bot)
        connect.summary = getString(R.string.lingo_pref_cards_waiting, pending)
        background(work = { connectionProblem(connection) }) { problem ->
            if (problem != null && account.connection == connection) {
                connect.summary = getString(problem) + "\n" + getString(R.string.lingo_pref_cards_waiting, pending)
            }
        }
    }

    private fun connectionProblem(connection: CurlCardsAccount.Connection): Int? = try {
        CurlCardsApi(connection.url, connection.token).checkConnection()
        null
    } catch (e: CurlCardsException) {
        if (e.kind == CurlCardsException.Kind.UNAUTHORIZED) {
            R.string.lingo_pref_cards_refused
        } else {
            R.string.lingo_pref_cards_offline
        }
    }

    private fun connectCards() {
        val url = CurlCardsApi.baseUrl(settings.cardsUrl, allowHttp = BuildConfig.DEBUG)
        if (url == null) {
            toast(getString(R.string.lingo_cards_bad_url))
            return
        }
        CurlCardsPairingDialog(requireActivity(), url, account) {
            if (isAdded) {
                toast(getString(R.string.lingo_cards_connected))
                exportPending(quiet = true)
            }
        }.show()
    }

    private fun confirmDisconnect() {
        val connection = account.connection ?: return
        showSettingsConfirmationDialog(
            title = getString(R.string.lingo_cards_disconnect_title),
            message = getString(R.string.lingo_cards_disconnect_message),
            confirmText = getString(R.string.lingo_cards_disconnect_confirm),
        ) {
            account.clear()
            background(
                work = {
                    // Best effort: an unreachable server keeps listing the device until /devices removes it.
                    runCatching { CurlCardsApi(connection.url, connection.token).disconnect() }
                },
            ) { refresh() }
        }
    }

    private fun showSavedWords() {
        background(work = { db.listSaved() }) { words ->
            if (words.isEmpty()) {
                toast(getString(R.string.lingo_pref_saved_words_empty))
                return@background
            }
            showSettingsChoiceDialog(
                title = getString(R.string.lingo_pref_saved_words_title),
                items = words.map { word ->
                    val inAnki = word.isIn(Destination.ANKI)
                    val state = listOfNotNull(
                        getString(if (inAnki) R.string.lingo_saved_word_in_anki else R.string.lingo_saved_word_pending),
                        getString(R.string.lingo_saved_word_in_telegram).takeIf { word.isIn(Destination.CARDS) },
                    ).joinToString(" · ")
                    SettingsChoiceItem(
                        title = "${word.term} — ${word.translation}",
                        detail = "${word.sentence}\n$state",
                    ) { confirmDelete(word) }
                },
            )
        }
    }

    private fun confirmDelete(word: SavedTerm) {
        showSettingsConfirmationDialog(
            title = getString(R.string.lingo_delete_word_title, word.term),
            message = getString(R.string.lingo_delete_word_message),
            confirmText = getString(R.string.lingo_delete_word_confirm),
        ) {
            background(work = { db.deleteSaved(word.id) }) { refresh() }
        }
    }

    private fun offerAnkiInstall() {
        AnkiInstallPrompt.show(requireContext(), settings) {
            findPreference<TwoStatePreference>(LingoSettings.KEY_ANKI_ENABLED)?.isChecked = false
        }
    }

    /** Sends waiting words everywhere they can go. [quiet]: only counts, no questions or messages. */
    private fun exportPending(quiet: Boolean = false) {
        val context = requireContext()
        val anki = AnkiDroidExporter(context, settings)
        val ankiReady = settings.ankiEnabled && anki.isInstalled() && anki.hasPermission()
        when {
            quiet || ankiReady -> Unit
            settings.ankiEnabled && anki.isInstalled() -> {
                requestAnkiPermission.launch(AnkiDroidExporter.PERMISSION)
                return
            }
            account.connected -> Unit
            settings.ankiEnabled -> return offerAnkiInstall()
            else -> return toast(getString(R.string.lingo_export_disabled))
        }
        val destinations = buildSet {
            if (ankiReady) add(Destination.ANKI)
            if (account.connected) add(Destination.CARDS)
        }
        background(
            work = {
                val store = LearningStore(db, listOf(anki, CurlCardsExporter(context, settings, account)))
                destinations.sumOf(db::countPending) to store.exportPending(destinations).values.sum()
            },
        ) { (waiting, sent) ->
            if (!quiet) {
                toast(
                    when {
                        waiting == 0L -> getString(R.string.lingo_export_nothing)
                        sent > 0 -> getString(R.string.lingo_export_result, sent)
                        else -> getString(R.string.lingo_export_failed)
                    },
                )
            }
            refresh()
        }
    }

    private fun confirmClearCache() {
        showSettingsConfirmationDialog(
            title = getString(R.string.lingo_pref_clear_cache_title),
            message = getString(R.string.lingo_clear_cache_message),
            confirmText = getString(R.string.lingo_clear_cache_confirm),
        ) {
            background(work = { db.clearCache() }) {
                toast(getString(R.string.lingo_cache_cleared))
                refresh()
            }
        }
    }

    /** Runs [work] on the database thread, then [done] on the main thread if still shown. */
    private fun <T> background(work: () -> T, done: (T) -> Unit) {
        if (io.isShutdown) return
        io.execute {
            val result = try {
                work()
            } catch (e: SQLException) {
                activity?.runOnUiThread { if (isAdded) toast(getString(R.string.lingo_database_error, e.message)) }
                return@execute
            }
            activity?.runOnUiThread { if (isAdded) done(result) }
        }
    }

    private fun toast(text: String) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val KEY_CARDS_CONNECT = "cards_connect"
        const val KEY_ANKI_OPEN = "anki_open"
        const val KEY_SAVED_WORDS = "saved_words"
        const val KEY_EXPORT_PENDING = "export_pending"
        const val KEY_CLEAR_CACHE = "clear_cache"
        const val KEY_FORGET_PHONES = "forget_phones"
    }
}
