package com.greensnow.adbrowser.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class BookmarkItem(
    val id: Long,
    val title: String,
    val url: String,
    val createdAt: Long
)

data class HistoryItem(
    val id: Long,
    val title: String,
    val url: String,
    val visitedAt: Long
)

data class FrequentSite(
    val title: String,
    val url: String,
    val visitCount: Int
)

class BrowserDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE bookmarks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL UNIQUE,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                url TEXT NOT NULL,
                visited_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_history_visited ON history(visited_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Initial schema version 1
    }

    fun addBookmark(title: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        val values = ContentValues().apply {
            put("title", title.ifBlank { cleanUrl })
            put("url", cleanUrl)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeBookmarkByUrl(url: String) {
        writableDatabase.delete("bookmarks", "url = ?", arrayOf(url.trim()))
    }

    fun isBookmarked(url: String): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM bookmarks WHERE url = ? LIMIT 1",
            arrayOf(url.trim())
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    fun getAllBookmarks(): List<BookmarkItem> {
        val result = mutableListOf<BookmarkItem>()
        readableDatabase.rawQuery(
            "SELECT id, title, url, created_at FROM bookmarks ORDER BY created_at DESC, id DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    BookmarkItem(
                        id = cursor.getLong(0),
                        title = cursor.getString(1),
                        url = cursor.getString(2),
                        createdAt = cursor.getLong(3)
                    )
                )
            }
        }
        return result
    }

    fun recordHistory(title: String, url: String, isPrivate: Boolean) {
        if (isPrivate) return
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() ||
            cleanUrl.startsWith("about:", ignoreCase = true) ||
            cleanUrl.startsWith("moz-extension:", ignoreCase = true)
        ) {
            return
        }
        val values = ContentValues().apply {
            put("title", title.ifBlank { cleanUrl })
            put("url", cleanUrl)
            put("visited_at", System.currentTimeMillis())
        }
        writableDatabase.insert("history", null, values)
    }

    fun updateLatestHistoryTitle(url: String, title: String, isPrivate: Boolean) {
        if (isPrivate) return
        val cleanUrl = url.trim()
        val cleanTitle = title.trim()
        if (cleanUrl.isEmpty() || cleanTitle.isEmpty()) return
        if (cleanUrl.startsWith("about:", ignoreCase = true) ||
            cleanUrl.startsWith("moz-extension:", ignoreCase = true)
        ) {
            return
        }
        val latestId = readableDatabase.rawQuery(
            "SELECT id FROM history WHERE url = ? ORDER BY visited_at DESC, id DESC LIMIT 1",
            arrayOf(cleanUrl)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        } ?: return

        val values = ContentValues().apply {
            put("title", cleanTitle)
        }
        writableDatabase.update("history", values, "id = ?", arrayOf(latestId.toString()))
    }

    fun getHistory(query: String = ""): List<HistoryItem> {
        val trimmed = query.trim()
        val sql: String
        val args: Array<String>?
        if (trimmed.isEmpty()) {
            sql = "SELECT id, title, url, visited_at FROM history ORDER BY visited_at DESC, id DESC LIMIT 500"
            args = null
        } else {
            val like = "%$trimmed%"
            sql = "SELECT id, title, url, visited_at FROM history WHERE title LIKE ? OR url LIKE ? ORDER BY visited_at DESC, id DESC LIMIT 500"
            args = arrayOf(like, like)
        }
        val result = mutableListOf<HistoryItem>()
        readableDatabase.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    HistoryItem(
                        id = cursor.getLong(0),
                        title = cursor.getString(1),
                        url = cursor.getString(2),
                        visitedAt = cursor.getLong(3)
                    )
                )
            }
        }
        return result
    }

    fun deleteHistoryItem(id: Long) {
        writableDatabase.delete("history", "id = ?", arrayOf(id.toString()))
    }

    fun clearHistory() {
        writableDatabase.delete("history", null, null)
    }

    fun getFrequentSites(limit: Int = 6): List<FrequentSite> {
        val safeLimit = limit.coerceAtLeast(1)
        val result = mutableListOf<FrequentSite>()
        readableDatabase.rawQuery(
            """
            SELECT MAX(title), url, COUNT(*) AS visit_count
            FROM history
            GROUP BY url
            ORDER BY visit_count DESC, MAX(visited_at) DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(safeLimit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    FrequentSite(
                        title = cursor.getString(0),
                        url = cursor.getString(1),
                        visitCount = cursor.getInt(2)
                    )
                )
            }
        }
        return result
    }

    companion object {
        private const val DB_NAME = "adbrowser.db"
        private const val DB_VERSION = 1
    }
}
