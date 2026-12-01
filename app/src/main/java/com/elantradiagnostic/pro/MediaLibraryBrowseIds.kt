package com.elantradiagnostic.pro

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Stable IDs for the hierarchical local-audio tree exposed to Android Auto.
 * Album IDs use MediaStore's album row ID; artist IDs are URL-encoded names.
 */
internal object MediaLibraryBrowseIds {
    const val ROOT = "elantra_local_music"
    const val ALL_TRACKS = "$ROOT:all_tracks"
    const val ARTISTS = "$ROOT:artists"
    const val ALBUMS = "$ROOT:albums"

    private const val ARTIST_PREFIX = "$ROOT:artist:"
    private const val ALBUM_PREFIX = "$ROOT:album:"

    fun artistId(name: String): String {
        require(name.isNotBlank()) { "Artist name must not be blank" }
        return ARTIST_PREFIX + URLEncoder.encode(name, "UTF-8")
    }

    fun artistName(mediaId: String): String? {
        if (!mediaId.startsWith(ARTIST_PREFIX)) return null
        val encodedName = mediaId.removePrefix(ARTIST_PREFIX)
        if (encodedName.isBlank()) return null

        return try {
            URLDecoder.decode(encodedName, "UTF-8").takeIf { it.isNotBlank() }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun albumId(albumStoreId: Long): String {
        require(albumStoreId >= 0L) { "Album ID must not be negative" }
        return ALBUM_PREFIX + albumStoreId
    }

    fun albumStoreId(mediaId: String): Long? {
        if (!mediaId.startsWith(ALBUM_PREFIX)) return null
        return mediaId.removePrefix(ALBUM_PREFIX)
            .toLongOrNull()
            ?.takeIf { it >= 0L }
    }
}
