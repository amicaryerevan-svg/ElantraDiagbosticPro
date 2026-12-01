package com.elantradiagnostic.pro

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibraryRefreshTargetsTest {

    @Test
    fun alwaysRefreshesTrackArtistAndAlbumCategories() {
        assertEquals(
            listOf(
                MediaLibraryBrowseIds.ALL_TRACKS,
                MediaLibraryBrowseIds.ARTISTS,
                MediaLibraryBrowseIds.ALBUMS
            ),
            MediaLibraryRefreshTargets.parentIds(emptyList())
        )
    }

    @Test
    fun includesOnlyDistinctValidArtistAndAlbumFolders() {
        val artistId = MediaLibraryBrowseIds.artistId("Исполнитель / Live")
        val albumId = MediaLibraryBrowseIds.albumId(73L)
        assertEquals(
            listOf(
                MediaLibraryBrowseIds.ALL_TRACKS,
                MediaLibraryBrowseIds.ARTISTS,
                MediaLibraryBrowseIds.ALBUMS,
                artistId,
                albumId
            ),
            MediaLibraryRefreshTargets.parentIds(
                listOf(artistId, MediaLibraryBrowseIds.ROOT, artistId, "invalid"),
                listOf(albumId, MediaLibraryBrowseIds.ALBUMS, albumId, "invalid")
            )
        )
    }

    @Test
    fun doesNotRefreshStableRootOrMalformedFolderIds() {
        assertEquals(
            listOf(
                MediaLibraryBrowseIds.ALL_TRACKS,
                MediaLibraryBrowseIds.ARTISTS,
                MediaLibraryBrowseIds.ALBUMS
            ),
            MediaLibraryRefreshTargets.parentIds(
                listOf(
                    MediaLibraryBrowseIds.ROOT,
                    "elantra_local_music:artist:",
                    "elantra_local_music:artist:%ZZ"
                ),
                listOf(
                    MediaLibraryBrowseIds.ROOT,
                    "elantra_local_music:album:",
                    "elantra_local_music:album:-1"
                )
            )
        )
    }
}
