package com.elantradiagnostic.pro

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaLibraryRefreshTargetsTest {

    @Test
    fun alwaysRefreshesTrackAndArtistCategories() {
        assertEquals(
            listOf(MediaLibraryBrowseIds.ALL_TRACKS, MediaLibraryBrowseIds.ARTISTS),
            MediaLibraryRefreshTargets.parentIds(emptyList())
        )
    }

    @Test
    fun includesOnlyDistinctValidArtistFolders() {
        val artistId = MediaLibraryBrowseIds.artistId("Исполнитель / Live")
        assertEquals(
            listOf(
                MediaLibraryBrowseIds.ALL_TRACKS,
                MediaLibraryBrowseIds.ARTISTS,
                artistId
            ),
            MediaLibraryRefreshTargets.parentIds(
                listOf(artistId, MediaLibraryBrowseIds.ROOT, artistId, "invalid")
            )
        )
    }

    @Test
    fun doesNotRefreshTheStableRootOrMalformedArtistIds() {
        assertEquals(
            listOf(MediaLibraryBrowseIds.ALL_TRACKS, MediaLibraryBrowseIds.ARTISTS),
            MediaLibraryRefreshTargets.parentIds(
                listOf(
                    MediaLibraryBrowseIds.ROOT,
                    "elantra_local_music:artist:",
                    "elantra_local_music:artist:%ZZ"
                )
            )
        )
    }
}
