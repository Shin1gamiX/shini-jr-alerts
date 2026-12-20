package com.shin1gamix.shinijralerts

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal class AlertStore(context: Context) : SQLiteOpenHelper(context, "alerts.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE alerts (
                id TEXT NOT NULL PRIMARY KEY,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                link TEXT,
                received_at INTEGER NOT NULL,
                importance TEXT NOT NULL DEFAULT 'medium',
                sent_at INTEGER
            )""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1..2 && newVersion == 3) { "Unsupported alert database migration from $oldVersion to $newVersion" }
        if (oldVersion == 1) {
            db.execSQL("ALTER TABLE alerts ADD COLUMN importance TEXT NOT NULL DEFAULT 'medium'")
        }
        db.execSQL("ALTER TABLE alerts ADD COLUMN sent_at INTEGER")
    }

    // Null means the ID was already present. A successful insert returns any IDs
    // evicted from history so their notification taps never point at missing rows.
    fun insert(alert: Alert): List<String>? {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("id", alert.id)
            put("title", alert.title)
            put("body", alert.body)
            put("link", alert.link)
            put("received_at", alert.receivedAt)
            put("importance", alert.importance.wireName)
            put("sent_at", alert.sentAt)
        }
        db.beginTransaction()
        try {
            val rowId = db.insertWithOnConflict("alerts", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            if (rowId == -1L) return null
            val evicted = mutableListOf<String>()
            db.rawQuery(
                "SELECT id FROM alerts ORDER BY rowid DESC LIMIT -1 OFFSET $HISTORY_LIMIT",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) evicted += cursor.getString(0)
            }
            for (id in evicted) db.delete("alerts", "id = ?", arrayOf(id))
            db.setTransactionSuccessful()
            return evicted
        } finally {
            db.endTransaction()
        }
    }

    fun recent(): List<Alert> =
        readableDatabase.rawQuery("SELECT $COLUMNS FROM alerts ORDER BY COALESCE(sent_at, received_at) DESC, rowid DESC", null)
            .use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.toAlert()) }
            }

    fun find(id: String): Alert? =
        readableDatabase.rawQuery("SELECT $COLUMNS FROM alerts WHERE id = ?", arrayOf(id))
            .use { cursor -> if (cursor.moveToFirst()) cursor.toAlert() else null }

    private fun Cursor.toAlert() =
        Alert(
            id = getString(0), title = getString(1), body = getString(2), link = getString(3),
            receivedAt = getLong(4), importance = AlertImportance.fromWireName(getString(5)),
            sentAt = if (isNull(6)) null else getLong(6),
        )

    private companion object {
        const val COLUMNS = "id, title, body, link, received_at, importance, sent_at"
        const val HISTORY_LIMIT = 100
    }
}
