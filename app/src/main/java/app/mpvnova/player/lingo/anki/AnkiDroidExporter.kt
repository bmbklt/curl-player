package app.mpvnova.player.lingo.anki

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import app.mpvnova.player.lingo.settings.LingoSettings
import app.mpvnova.player.lingo.store.SavedTerm
import java.io.File

/**
 * Adds notes to AnkiDroid through its content provider ("FlashCardsContract"). The calls
 * follow AnkiDroid's public API; the provider is used directly so the fork doesn't need a
 * JitPack dependency or AnkiDroid's GPL API library.
 *
 * AnkiDroid syncs the new cards to AnkiWeb by itself (on open/close or when asked to).
 */
class AnkiDroidExporter(context: Context, private val settings: LingoSettings) : CardExporter {

    override val destination = Destination.ANKI

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val audio = PronunciationAudio.cached(appContext)

    fun isInstalled(): Boolean = isInstalled(appContext)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, PERMISSION) == PackageManager.PERMISSION_GRANTED

    // The provider runs in AnkiDroid's process: any runtime failure there arrives here as some
    // RuntimeException, and it must not take the player down.
    @Suppress("TooGenericExceptionCaught")
    override fun export(term: SavedTerm): ExportResult = when {
        !settings.ankiEnabled -> ExportResult.Disabled
        !isInstalled() -> ExportResult.NotInstalled
        !hasPermission() -> ExportResult.NoPermission
        else -> try {
            val deck = settings.ankiDeck
            val deckId = findDeck(deck) ?: createDeck(deck)
            val modelId = findModel() ?: createModel(deckId)
            ExportResult.Added(addNote(modelId, deckId, term, audioTags(term)), deck)
        } catch (_: SecurityException) {
            ExportResult.NoPermission
        } catch (e: RuntimeException) {
            ExportResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun findDeck(name: String): Long? =
        resolver.query(DECKS_URI, arrayOf(DECK_ID, DECK_NAME), null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DECK_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DECK_NAME)
            cursor.rows { cursor.getLong(idColumn) to cursor.getString(nameColumn) }
                .firstOrNull { (_, deckName) -> deckName.equals(name, ignoreCase = true) }?.first
        }

    private fun createDeck(name: String): Long =
        insert(DECKS_URI, ContentValues().apply { put(DECK_NAME, name) })

    private fun findModel(): Long? =
        resolver.query(MODELS_URI, arrayOf(ID, MODEL_NAME), null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MODEL_NAME)
            cursor.rows { cursor.getLong(idColumn) to cursor.getString(nameColumn) }
                .firstOrNull { (_, name) -> name == AnkiNote.MODEL_NAME }?.first
        }

    private fun createModel(deckId: Long): Long {
        val modelUri = resolver.insert(MODELS_URI, ContentValues().apply {
            put(MODEL_NAME, AnkiNote.MODEL_NAME)
            put(FIELD_NAMES, AnkiNote.joinFields(AnkiNote.FIELDS))
            put(NUM_CARDS, 1)
            put(CSS, AnkiNote.CSS)
            put(DECK_ID, deckId)
            put(SORT_FIELD_INDEX, 0)
        }) ?: throw IllegalStateException("AnkiDroid refused the note type")
        val template = Uri.withAppendedPath(Uri.withAppendedPath(modelUri, "templates"), "0")
        resolver.update(template, ContentValues().apply {
            put(TEMPLATE_NAME, AnkiNote.CARD_NAME)
            put(QUESTION_FORMAT, AnkiNote.FRONT)
            put(ANSWER_FORMAT, AnkiNote.BACK)
        }, null, null)
        return idOf(modelUri)
    }

    private fun addNote(modelId: Long, deckId: Long, term: SavedTerm, audio: String): Long {
        val noteUri = resolver.insert(NOTES_URI, ContentValues().apply {
            put(NOTE_MODEL_ID, modelId)
            put(NOTE_FIELDS, AnkiNote.joinFields(AnkiNote.fields(term, audio)))
            put(NOTE_TAGS, AnkiNote.joinTags(AnkiNote.tags(term)))
        }) ?: throw IllegalStateException("AnkiDroid refused the note")
        // New cards go to the note type's deck; move them to this language's deck.
        val cardsUri = Uri.withAppendedPath(noteUri, "cards")
        val ords = resolver.query(cardsUri, arrayOf(CARD_ORD), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndexOrThrow(CARD_ORD)
            buildList { while (cursor.moveToNext()) add(cursor.getString(column)) }
        }.orEmpty()
        val moveToDeck = ContentValues().apply { put(DECK_ID, deckId) }
        ords.forEach { ord -> resolver.update(Uri.withAppendedPath(cardsUri, ord), moveToDeck, null, null) }
        return idOf(noteUri)
    }

    /**
     * "US [sound:...] UK [sound:...]" (or a single "[sound:...]") for the term, added to
     * AnkiDroid's media; empty when audio is off or nothing could be had. Never stops the card.
     */
    private fun audioTags(term: SavedTerm): String {
        if (!settings.ankiAudio) return ""
        return audio.fetch(term.term, term.sourceLanguage).mapNotNull { recording ->
            addMedia(recording.file)?.let { tag -> listOfNotNull(recording.label, tag).joinToString(" ") }
        }.joinToString(" ")
    }

    @Suppress("TooGenericExceptionCaught") // provider failures arrive as any RuntimeException
    private fun addMedia(file: File): String? {
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        appContext.grantUriPermission(PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            val added = resolver.insert(MEDIA_URI, ContentValues().apply {
                put(MEDIA_FILE_URI, uri.toString())
                put(MEDIA_PREFERRED_NAME, file.nameWithoutExtension)
            })
            added?.path?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }?.let { "[sound:$it]" }
        } catch (e: RuntimeException) {
            Log.w(TAG, "AnkiDroid refused the audio: ${e.message}")
            null
        } finally {
            appContext.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun <T> Cursor.rows(read: () -> T): Sequence<T> =
        generateSequence { if (moveToNext()) read() else null }

    private fun insert(uri: Uri, values: ContentValues): Long =
        idOf(resolver.insert(uri, values) ?: throw IllegalStateException("AnkiDroid refused $uri"))

    private fun idOf(uri: Uri): Long =
        uri.lastPathSegment?.toLongOrNull() ?: throw IllegalStateException("Unexpected AnkiDroid uri $uri")

    companion object {
        /** Opens AnkiDroid; returns false if it isn't installed. */
        fun open(context: Context): Boolean {
            val pm = context.packageManager
            val intent = pm.getLeanbackLaunchIntentForPackage(PACKAGE) ?: pm.getLaunchIntentForPackage(PACKAGE)
                ?: return false
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }

        /** Asks AnkiDroid to sync with AnkiWeb; it comes to the front to do it. */
        fun requestSync(context: Context): Boolean {
            val intent = Intent(ACTION_SYNC).setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (context.packageManager.resolveActivity(intent, 0) == null) return false
            context.startActivity(intent)
            return true
        }

        fun isInstalled(context: Context): Boolean =
            context.packageManager.resolveContentProvider(AUTHORITY, 0) != null

        const val PACKAGE = "com.ichi2.anki"
        const val PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"

        /** Asks AnkiDroid to sync with AnkiWeb (it brings AnkiDroid to the front). */
        const val ACTION_SYNC = "com.ichi2.anki.DO_SYNC"

        private const val AUTHORITY = "com.ichi2.anki.flashcards"
        private val BASE_URI: Uri = Uri.parse("content://$AUTHORITY")
        private val DECKS_URI: Uri = Uri.withAppendedPath(BASE_URI, "decks")
        private val MODELS_URI: Uri = Uri.withAppendedPath(BASE_URI, "models")
        private val NOTES_URI: Uri = Uri.withAppendedPath(BASE_URI, "notes")
        private val MEDIA_URI: Uri = Uri.withAppendedPath(BASE_URI, "media")
        private const val MEDIA_FILE_URI = "file_uri"
        private const val MEDIA_PREFERRED_NAME = "preferred_name"
        private const val TAG = "Lingo"

        // Column names of AnkiDroid's FlashCardsContract.
        private const val ID = "_id"
        private const val DECK_ID = "deck_id"
        private const val DECK_NAME = "deck_name"
        private const val MODEL_NAME = "name"
        private const val FIELD_NAMES = "field_names"
        private const val NUM_CARDS = "num_cards"
        private const val CSS = "css"
        private const val SORT_FIELD_INDEX = "sort_field_index"
        private const val TEMPLATE_NAME = "card_template_name"
        private const val QUESTION_FORMAT = "question_format"
        private const val ANSWER_FORMAT = "answer_format"
        private const val NOTE_MODEL_ID = "mid"
        private const val NOTE_FIELDS = "flds"
        private const val NOTE_TAGS = "tags"
        private const val CARD_ORD = "ord"
    }
}
