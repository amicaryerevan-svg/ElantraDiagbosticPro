package com.elantradiagnostic.pro

/**
 * Media-library parents whose children can change when MediaStore audio changes.
 * The root itself is stable; its category entries are stable, but their children are not.
 */
internal object MediaLibraryRefreshTargets {
    fun parentIds(
        recentArtistFolderIds: Iterable<String>,
        recentAlbumFolderIds: Iterable<String> = emptyList()
    ): List<String> {
        val result = mutableListOf(
            MediaLibraryBrowseIds.ALL_TRACKS,
            MediaLibraryBrowseIds.ARTISTS,
            MediaLibraryBrowseIds.ALBUMS
        )
        recentArtistFolderIds.forEach { id ->
            if (MediaLibraryBrowseIds.artistName(id) != null) result += id
        }
        recentAlbumFolderIds.forEach { id ->
            if (MediaLibraryBrowseIds.albumStoreId(id) != null) result += id
        }
        return result.distinct()
    }
}
