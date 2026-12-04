package io.github.podplayer

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Album art by track id, cached in memory. Needs Android 10+ (ContentResolver.loadThumbnail). */
object Art {
    private val cache = LruCache<Long, ImageBitmap>(48)
    private val missing: MutableSet<Long> = ConcurrentHashMap.newKeySet<Long>()

    suspend fun load(ctx: Context, trackId: Long): ImageBitmap? {
        if (trackId < 0L || Build.VERSION.SDK_INT < 29) return null
        cache.get(trackId)?.let { return it }
        if (trackId in missing) return null
        return withContext(Dispatchers.IO) {
            try {
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, trackId)
                val bmp = ctx.contentResolver.loadThumbnail(uri, Size(320, 320), null).asImageBitmap()
                cache.put(trackId, bmp)
                bmp
            } catch (e: Exception) {
                missing.add(trackId)
                null
            }
        }
    }
}
