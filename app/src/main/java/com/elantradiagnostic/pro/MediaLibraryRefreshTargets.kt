package com.elantradiagnostic.pro

/**
 * Media-library parents whose children can change when MediaStore audio changes.
 * The root itself is stable; its two category entries do not change.
 */
internal object MediaLibraryRefreshTargets {
    fun parentIds(recentArtistFolderIds: Iterable<String>): List<String> {
        val result = mutableListOf(
            MediaLibraryBrowseIds.ALL_TRACKS,
            MediaLibraryBrowseIds.ARTISTS
        )
        recentArtistFolderIds.forEach { id ->
            if (MediaLibraryBrowseIds.artistName(id) != null) result += id
        }
        return result.distinct()
    }
}
