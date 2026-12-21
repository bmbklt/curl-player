package app.mpvnova.player.lingo.translate

import app.mpvnova.player.lingo.morph.WordForms
import java.util.Locale
import java.util.concurrent.Executor

/** Simple string key-value cache for lookup results. */
interface LookupCache {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/** What the user asked to look up. */
data class LookupRequest(
    /** Selected word or phrase, as written in the line; empty to translate only the line. */
    val selection: String,
    val isPhrase: Boolean,
    /** The whole subtitle line (single-line form). */
    val line: String,
    val pair: LanguagePair,
    /** Translate [line] too (Settings → Translate the whole line). */
    val translateLine: Boolean = true,
) {
    /** Touch word mode opens with no word picked yet: only the line is translated. */
    val isLineOnly: Boolean get() = selection.isBlank()
}

enum class LookupState {
    LOADING,
    DONE,
    FALLBACK,
    FAILED,

    /** Not asked for (the line translation is turned off). */
    SKIPPED,
}

/** Progressive result: the word part and the line part arrive independently. */
data class LookupResult(
    val request: LookupRequest,
    val entry: DictionaryEntry? = null,
    /** Irregular forms of the word's dictionary form, e.g. [blow, blew, blown]. */
    val forms: List<String>? = null,
    val entryState: LookupState = LookupState.LOADING,
    val lineTranslation: String? = null,
    val lineProvider: String? = null,
    val lineState: LookupState = LookupState.LOADING,
)

/** Lets the caller drop results of a lookup the user moved away from. */
fun interface Cancellable {
    fun cancel()
}

/**
 * Runs a lookup across providers in order, with caching and fallback:
 *  - a single word goes to the dictionaries; if all fail, the translators translate it;
 *  - a phrase goes to the translators;
 *  - the whole line goes to the translators in parallel.
 * Results are delivered through [deliver] (the UI thread in the app).
 */
class LookupService(
    private val dictionaries: List<Dictionary>,
    private val translators: List<Translator>,
    private val cache: LookupCache?,
    private val worker: Executor,
    private val deliver: Executor,
    /** Told why a provider failed, e.g. to log it. Called on the worker thread. */
    private val onProviderError: (providerId: String, error: TranslationUnavailableException) -> Unit = { _, _ -> },
) {

    fun lookup(request: LookupRequest, onUpdate: (LookupResult) -> Unit): Cancellable {
        val job = Job(request, onUpdate)
        job.publish()
        if (!request.isLineOnly) worker.execute { job.resolveEntry() }
        if (request.translateLine) worker.execute { job.resolveLine() }
        return Cancellable { job.cancelled = true }
    }

    private inner class Job(private val request: LookupRequest, private val onUpdate: (LookupResult) -> Unit) {
        @Volatile var cancelled = false
        private var result = LookupResult(
            request,
            entryState = if (request.isLineOnly) LookupState.SKIPPED else LookupState.LOADING,
            lineState = if (request.translateLine) LookupState.LOADING else LookupState.SKIPPED,
        )
        private val lock = Any()

        fun publish() {
            val snapshot = synchronized(lock) { result }
            deliver.execute { if (!cancelled) onUpdate(snapshot) }
        }

        private fun update(change: (LookupResult) -> LookupResult) {
            if (cancelled) return
            synchronized(lock) { result = change(result) }
            publish()
        }

        fun resolveEntry() {
            val pair = request.pair
            val term = request.selection
            val entry = if (request.isPhrase) null else lookupInDictionaries(term, pair)
            if (entry != null) {
                update { it.copy(entry = entry, forms = formsFor(entry, pair), entryState = LookupState.DONE) }
                return
            }
            val translated = translateText(term, pair)
            if (translated == null) {
                update { it.copy(entryState = LookupState.FAILED) }
                return
            }
            val (text, translator) = translated
            val fallbackEntry = DictionaryEntry(term = term, translation = text, provider = translator.id)
            val forms = if (request.isPhrase) null else formsFor(fallbackEntry, pair)
            val state = if (translator.offline && !request.isPhrase) LookupState.FALLBACK else LookupState.DONE
            update { it.copy(entry = fallbackEntry, forms = forms, entryState = state) }
        }

        fun resolveLine() {
            val translated = translateText(request.line, request.pair)
            if (translated == null) {
                update { it.copy(lineState = LookupState.FAILED) }
                return
            }
            val (text, translator) = translated
            val state = if (translator.offline) LookupState.FALLBACK else LookupState.DONE
            update { it.copy(lineTranslation = text, lineProvider = translator.id, lineState = state) }
        }

        private fun lookupInDictionaries(term: String, pair: LanguagePair): DictionaryEntry? =
            dictionaries.firstNotNullOfOrNull { if (cancelled) null else lookupIn(it, term, pair) }

        private fun lookupIn(dictionary: Dictionary, term: String, pair: LanguagePair): DictionaryEntry? {
            val key = cacheKey("dict", dictionary.id, pair, term)
            val cached = cache?.get(key)?.let { runCatching { DictionaryEntry.fromJson(it) }.getOrNull() }
            if (cached != null) return cached
            val entry = try {
                dictionary.lookup(term, pair)
            } catch (e: TranslationUnavailableException) {
                onProviderError(dictionary.id, e)
                null
            }
            if (entry != null) cache?.put(key, entry.toJson())
            return entry
        }

        private fun translateText(text: String, pair: LanguagePair): Pair<String, Translator>? =
            translators.firstNotNullOfOrNull { if (cancelled) null else translateWith(it, text, pair)?.to(it) }

        private fun translateWith(translator: Translator, text: String, pair: LanguagePair): String? {
            val key = cacheKey("tr", translator.id, pair, text)
            cache?.get(key)?.let { return it }
            val translated = try {
                translator.translate(text, pair)
            } catch (e: TranslationUnavailableException) {
                onProviderError(translator.id, e)
                null
            }
            // Offline results are cheap to redo and may be worse: only cache online ones.
            if (translated != null && !translator.offline) cache?.put(key, translated)
            return translated
        }
    }

    private fun formsFor(entry: DictionaryEntry, pair: LanguagePair): List<String>? {
        val forms = WordForms.forLanguage(pair.source) ?: return null
        val base = entry.baseForm ?: forms.baseOf(entry.term) ?: entry.term
        return forms.formsOf(base)
    }

    private fun cacheKey(kind: String, provider: String, pair: LanguagePair, text: String) =
        "$kind|$provider|${pair.key}|${text.trim().lowercase(Locale.ROOT)}"
}
