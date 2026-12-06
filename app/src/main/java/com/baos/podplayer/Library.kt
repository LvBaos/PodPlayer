package com.baos.podplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.Collator
import java.util.Locale

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val trackNo: Int,
    val dir: String,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
}

object Library {
    /** Folders that are almost never "music": excluded on first scan (user can change in Settings). */
    val DEFAULT_EXCLUDE = Regex("(?i)ringtone|notification|alarm|recording|voice ?recorder|/call|whatsapp|telegram|zalo|messenger")

    fun load(ctx: Context): List<Track> {
        val out = ArrayList<Track>()
        val cols = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATA,
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val order = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        try {
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, where, null, order,
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (c.moveToNext()) {
                    out += Track(
                        id = c.getLong(iId),
                        title = clean(c.getString(iTitle), "Unknown"),
                        artist = clean(c.getString(iArtist), "Unknown Artist"),
                        album = clean(c.getString(iAlbum), "Unknown Album"),
                        albumId = c.getLong(iAlbumId),
                        trackNo = c.getInt(iTrack) % 1000,
                        dir = (c.getString(iData) ?: "").substringBeforeLast('/', ""),
                    )
                }
            }
        } catch (e: SecurityException) {
            // permission not granted
        }
        // proper ordering for Vietnamese (and any accented) titles
        val collator = Collator.getInstance(Locale("vi"))
        out.sortWith(Comparator<Track> { a, b -> collator.compare(a.title, b.title) })
        return out
    }

    private fun clean(s: String?, fallback: String): String =
        if (s.isNullOrBlank() || s == "<unknown>") fallback else s
}
