package app.mpvnova.player.lingo.settings

import android.database.SQLException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import app.mpvnova.player.R
import app.mpvnova.player.lingo.anki.AnkiDroidExporter
import app.mpvnova.player.lingo.anki.AnkiInstallPrompt
import app.mpvnova.player.lingo.store.LearningStore
import app.mpvnova.player.lingo.store.LingoDb
import app.mpvnova.player.lingo.store.SavedTerm
import app.mpvnova.player.preferences.SettingsChoiceItem
import app.mpvnova.player.preferences.StyledPreferenceFragment
import app.mpvnova.player.preferences.showSettingsChoiceDialog
import app.mpvnova.player.preferences.showSettingsConfirmationDialog
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Settings → Language learning. Upstream's styled preference screen, stored in Lingo's own
 * preferences file, plus actions on saved words (list/delete, send to AnkiDroid, clear cache).
 */
class LingoPreferenceFragment : StyledPreferenceFragment(R.xml.pref_lingo) {

    private val settings by lazy { LingoSettings(requireContext()) }
    private val db by lazy { LingoDb(requireContext()) }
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
        languageList(LingoSettings.KEY_TARGET_LANGUAGE)
        languageList(LingoSettings.KEY_FALLBACK_SOURCE)?.summaryProvider =
            Preference.SummaryProvider<ListPreference> { getString(R.string.lingo_pref_source_summary, it.entry) }
        findPreference<EditTextPreference>(LingoSettings.KEY_ANKI_DECK)?.summaryProvider =
            Preference.SummaryProvider<EditTextPreference> {
                getString(R.string.lingo_pref_anki_deck_summary, settings.ankiDeckParent)
            }
        onClick(KEY_ANKI_OPEN) {
            if (!AnkiDroidExporter.open(requireContext())) offerAnkiInstall()
        }
        onClick(KEY_SAVED_WORDS) { showSavedWords() }
        onClick(KEY_EXPORT_PENDING) { exportPending() }
        onClick(KEY_CLEAR_CACHE) { confirmClearCache() }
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
        val installed = AnkiDroidExporter.isInstalled(requireContext())
        findPreference<Preference>(KEY_ANKI_OPEN)?.summary =
            if (installed) null else getString(R.string.lingo_pref_anki_not_installed)
        background(
            work = { Triple(db.countSaved(), db.countPending(), db.countCached()) },
        ) { (saved, pending, cached) ->
            findPreference<Preference>(KEY_SAVED_WORDS)?.summary = if (saved == 0L) {
                getString(R.string.lingo_pref_saved_words_empty)
            } else {
                getString(R.string.lingo_pref_saved_words_summary, saved, pending)
            }
            findPreference<Preference>(KEY_CLEAR_CACHE)?.summary =
                getString(R.string.lingo_pref_clear_cache_summary, cached)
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
                    val inAnki = word.ankiNoteId != null
                    val state = getString(
                        if (inAnki) R.string.lingo_saved_word_in_anki else R.string.lingo_saved_word_pending,
                    )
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

    private fun exportPending() {
        val context = requireContext()
        val exporter = AnkiDroidExporter(context, settings)
        when {
            !settings.ankiEnabled -> toast(getString(R.string.lingo_export_disabled))
            !exporter.isInstalled() -> offerAnkiInstall()
            !exporter.hasPermission() -> requestAnkiPermission.launch(AnkiDroidExporter.PERMISSION)
            else -> background(
                work = {
                    val waiting = db.countPending()
                    waiting to if (waiting > 0) LearningStore(db, exporter).exportPending() else 0
                },
            ) { (waiting, added) ->
                toast(
                    when {
                        waiting == 0L -> getString(R.string.lingo_export_nothing)
                        added > 0 -> getString(R.string.lingo_export_result, added)
                        else -> getString(R.string.lingo_export_failed, "—")
                    },
                )
                refresh()
            }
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
                activity?.runOnUiThread { if (isAdded) toast(getString(R.string.lingo_export_failed, e.message)) }
                return@execute
            }
            activity?.runOnUiThread { if (isAdded) done(result) }
        }
    }

    private fun toast(text: String) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val KEY_ANKI_OPEN = "anki_open"
        const val KEY_SAVED_WORDS = "saved_words"
        const val KEY_EXPORT_PENDING = "export_pending"
        const val KEY_CLEAR_CACHE = "clear_cache"
    }
}
