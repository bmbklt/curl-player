package app.mpvnova.player.lingo.store

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.mpvnova.player.lingo.anki.Destination
import app.mpvnova.player.lingo.translate.LookupCache
import app.mpvnova.player.lingo.translate.sensesFromJson
import app.mpvnova.player.lingo.translate.sensesToJson
import org.json.JSONArray

/**
 * The fork's own database (lingo.db), separate from anything upstream stores.
 * v1: lookup cache. v2: saved terms. v3: saved terms go to Curl Cards too.
 */
class LingoDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION),
    LookupCache,
    SavedTermDao {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_LOOKUP_CACHE)
        db.execSQL(CREATE_SAVED_TERM)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < VERSION_SAVED_TERMS) {
            db.execSQL(CREATE_SAVED_TERM)
        } else if (oldVersion < VERSION_CARDS) {
            db.execSQL("ALTER TABLE saved_term ADD COLUMN cards_id INTEGER")
            db.execSQL("UPDATE saved_term SET cards_id = ${SavedTerm.NOT_QUEUED}")
        }
    }

    override fun get(key: String): String? =
        readableDatabase.query("lookup_cache", arrayOf("value"), "key = ?", arrayOf(key), null, null, null)
            .use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    override fun put(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("lookup_cache", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun findSaved(sourceLanguage: String, targetLanguage: String, key: String): SavedTerm? =
        readableDatabase.query(
            SAVED, null, "source_lang = ? AND target_lang = ? AND term_key = ?",
            arrayOf(sourceLanguage, targetLanguage, key), null, null, null,
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toSavedTerm() else null }

    override fun insertSaved(term: SavedTerm): Long {
        val values = ContentValues().apply {
            put("source_lang", term.sourceLanguage)
            put("target_lang", term.targetLanguage)
            put("term", term.term)
            put("term_key", term.key)
            put("selection", term.selection)
            put("translation", term.translation)
            put("senses", sensesToJson(term.senses).toString())
            put("forms", term.forms?.let { JSONArray(it).toString() })
            put("pronunciation", term.pronunciation)
            put("sentence", term.sentence)
            put("sentence_translation", term.sentenceTranslation)
            put("media_title", term.mediaTitle)
            put("media_pos_ms", term.mediaPositionMs)
            put("created_at", term.createdAt)
        }
        return writableDatabase.insertOrThrow(SAVED, null, values)
    }

    override fun markExported(id: Long, destination: Destination, remoteId: Long) {
        val values = ContentValues().apply { put(column(destination), remoteId) }
        writableDatabase.update(SAVED, values, "id = ?", arrayOf(id.toString()))
    }

    override fun pendingExport(destination: Destination): List<SavedTerm> =
        readableDatabase.query(SAVED, null, "${column(destination)} IS NULL", null, null, null, "created_at")
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toSavedTerm()) } }

    /** Saved terms, newest first. */
    fun listSaved(): List<SavedTerm> =
        readableDatabase.query(SAVED, null, null, null, null, null, "created_at DESC")
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toSavedTerm()) } }

    fun deleteSaved(id: Long) {
        writableDatabase.delete(SAVED, "id = ?", arrayOf(id.toString()))
    }

    fun countSaved(): Long = DatabaseUtils.queryNumEntries(readableDatabase, SAVED)

    fun countPending(destination: Destination): Long =
        DatabaseUtils.queryNumEntries(readableDatabase, SAVED, "${column(destination)} IS NULL")

    fun countCached(): Long = DatabaseUtils.queryNumEntries(readableDatabase, "lookup_cache")

    fun clearCache() {
        writableDatabase.delete("lookup_cache", null, null)
    }

    private fun column(destination: Destination): String = when (destination) {
        Destination.ANKI -> "anki_note_id"
        Destination.CARDS -> "cards_id"
    }

    private fun Cursor.toSavedTerm() = SavedTerm(
        id = long("id")!!,
        sourceLanguage = string("source_lang")!!,
        targetLanguage = string("target_lang")!!,
        term = string("term")!!,
        selection = string("selection")!!,
        translation = string("translation")!!,
        senses = sensesFromJson(string("senses")?.let(::JSONArray)),
        forms = string("forms")?.let(::JSONArray)?.let { a -> (0 until a.length()).map(a::getString) },
        pronunciation = string("pronunciation"),
        sentence = string("sentence")!!,
        sentenceTranslation = string("sentence_translation"),
        mediaTitle = string("media_title"),
        mediaPositionMs = long("media_pos_ms"),
        createdAt = long("created_at")!!,
        ankiNoteId = long("anki_note_id"),
        cardsId = long("cards_id"),
    )

    private fun Cursor.string(column: String): String? =
        getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }

    private fun Cursor.long(column: String): Long? =
        getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }

    private companion object {
        const val NAME = "lingo.db"
        const val VERSION_SAVED_TERMS = 2
        const val VERSION_CARDS = 3
        const val VERSION = VERSION_CARDS
        const val SAVED = "saved_term"

        const val CREATE_LOOKUP_CACHE =
            "CREATE TABLE lookup_cache (key TEXT PRIMARY KEY, value TEXT NOT NULL, created_at INTEGER NOT NULL)"

        const val CREATE_SAVED_TERM = """
            CREATE TABLE saved_term (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_lang TEXT NOT NULL,
                target_lang TEXT NOT NULL,
                term TEXT NOT NULL,
                term_key TEXT NOT NULL,
                selection TEXT NOT NULL,
                translation TEXT NOT NULL,
                senses TEXT,
                forms TEXT,
                pronunciation TEXT,
                sentence TEXT NOT NULL,
                sentence_translation TEXT,
                media_title TEXT,
                media_pos_ms INTEGER,
                created_at INTEGER NOT NULL,
                anki_note_id INTEGER,
                cards_id INTEGER,
                UNIQUE (source_lang, target_lang, term_key)
            )"""
    }
}
