package app.mpvnova.player.lingo.translate.providers

import app.mpvnova.player.lingo.translate.LanguagePair
import app.mpvnova.player.lingo.translate.TranslationUnavailableException
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import com.google.mlkit.nl.translate.Translator as MlKitClient

/**
 * Google ML Kit on-device translation: the offline fallback. One translation per text,
 * no alternatives. Each language needs a ~30 MB model, downloaded once ([prefetch]).
 */
internal class MlKitTranslator : OfflineTranslator {

    override val id = "mlkit"
    override val offline = true

    private val clients = ConcurrentHashMap<String, MlKitClient>()

    override fun translate(text: String, pair: LanguagePair): String {
        val client = client(pair)
        val failure: Exception = try {
            // A missing model keeps downloading in the background (see prefetch); don't make the
            // viewer wait for it here.
            Tasks.await(client.downloadModelIfNeeded(), DOWNLOAD_WAIT_SEC, TimeUnit.SECONDS)
            return Tasks.await(client.translate(text), TRANSLATE_WAIT_SEC, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            e
        } catch (e: TimeoutException) {
            e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            e
        }
        throw TranslationUnavailableException("ML Kit: ${(failure.cause ?: failure).message}", failure)
    }

    override fun prefetch(pair: LanguagePair) {
        runCatching { client(pair).downloadModelIfNeeded() }
    }

    override fun close() {
        clients.values.forEach { it.close() }
        clients.clear()
    }

    private fun client(pair: LanguagePair): MlKitClient {
        val source = TranslateLanguage.fromLanguageTag(pair.source ?: DEFAULT_SOURCE)
            ?: throw TranslationUnavailableException("ML Kit has no model for ${pair.source}")
        val target = TranslateLanguage.fromLanguageTag(pair.target)
            ?: throw TranslationUnavailableException("ML Kit has no model for ${pair.target}")
        return clients.getOrPut("$source>$target") {
            Translation.getClient(
                TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build(),
            )
        }
    }

    private companion object {
        /** ML Kit can't detect the language itself; subtitles without a tag are usually English. */
        const val DEFAULT_SOURCE = "en"
        const val DOWNLOAD_WAIT_SEC = 3L
        const val TRANSLATE_WAIT_SEC = 10L
    }
}
