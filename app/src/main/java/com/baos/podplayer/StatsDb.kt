package com.baos.podplayer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Play count, last played time and star rating (0-5) per track id. */
data class Stat(val plays: Int, val last: Long, val rating: Int)

class StatsDb(ctx: Context) : SQLiteOpenHelper(ctx, "stats.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE stats (id INTEGER PRIMARY KEY, plays INTEGER NOT NULL DEFAULT 0, " +
                "last INTEGER NOT NULL DEFAULT 0, rating INTEGER NOT NULL DEFAULT 0)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    }

    fun loadAll(): Map<Long, Stat> {
        val out = HashMap<Long, Stat>()
        readableDatabase.rawQuery("SELECT id, plays, last, rating FROM stats", null).use { c ->
            while (c.moveToNext()) {
                out[c.getLong(0)] = Stat(c.getInt(1), c.getLong(2), c.getInt(3))
            }
        }
        return out
    }

    fun save(id: Long, s: Stat) {
        val cv = ContentValues()
        cv.put("id", id)
        cv.put("plays", s.plays)
        cv.put("last", s.last)
        cv.put("rating", s.rating)
        writableDatabase.insertWithOnConflict("stats", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }
}
