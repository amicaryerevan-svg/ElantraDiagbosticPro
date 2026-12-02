package com.elantradiagnostic.pro

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.os.Build
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.LinkedHashMap

/**
 * Loads small album covers for Media3 metadata.
 *
 * All calls are made by MediaLibraryTaskRunner, so the bounded LRU cache is worker-confined.
 * Android 10+ uses the supported ContentResolver thumbnail API; older devices simply omit art.
 */
internal class AlbumArtworkLoader(
    private val contentResolver: ContentResolver,
    private val apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val cache = LinkedHashMap<Long, ByteArray?>(16, 0.75f, true)

    fun load(albumStoreId: Long): ByteArray? {
        if (!supports(apiLevel, albumStoreId)) return null
        if (cache.containsKey(albumStoreId)) return cache[albumStoreId]

        val artworkData = try {
            val albumCollection = MediaStore.Audio.Albums.getContentUri(MediaStore.VOLUME_EXTERNAL)
            val albumUri = ContentUris.withAppendedId(albumCollection, albumStoreId)
            val bitmap = contentResolver.loadThumbnail(
                albumUri,
                Size(ARTWORK_SIZE_PX, ARTWORK_SIZE_PX),
                CancellationSignal()
            )
            try {
                ByteArrayOutputStream().use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                        null
                    } else {
                        output.toByteArray().takeIf {
                            it.isNotEmpty() && it.size <= MAX_ARTWORK_BYTES
                        }
                    }
                }
            } finally {
                bitmap.recycle()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }

        if (cache.size >= MAX_CACHED_ALBUMS) {
            val oldest = cache.entries.iterator()
            if (oldest.hasNext()) {
                oldest.next()
                oldest.remove()
            }
        }
        cache[albumStoreId] = artworkData
        return artworkData
    }

    fun clear() {
        cache.clear()
    }

    companion object {
        const val ARTWORK_SIZE_PX = 256
        const val MAX_ARTWORK_BYTES = 256 * 1024
        const val MAX_CACHED_ALBUMS = 24
        private const val JPEG_QUALITY = 82

        fun supports(apiLevel: Int, albumStoreId: Long): Boolean =
            apiLevel >= 29 && albumStoreId > 0L
    }
}
