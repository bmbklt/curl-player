package app.mpvnova.player.lingo.store

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.mpvnova.player.lingo.translate.LookupCache

/**
 * The fork's own database (lingo.db), separate from anything upstream stores.
 * v1: lookup cache. Saved words (phase 4) will be added with a version bump.
 */
class LingoDb(context: Context) : SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION), LookupCache {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE lookup_cache (key TEXT PRIMARY KEY, value TEXT NOT NULL, created_at INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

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

    private companion object {
        const val NAME = "lingo.db"
        const val VERSION = 1
    }
}
