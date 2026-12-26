package com.elantradiagnostic.pro

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalMediaSearchTest {
    private fun track(title: String, artist: String, album: String) =
        MediaItem.Builder().setMediaId(title).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()
        ).build()

    private val tracks = listOf(
        track("Night Drive", "Aram", "Road Songs"),
        track("Արև", "Արամ", "Երևան"),
        track("Drive Home", "The Band", "Night Drive")
    )

    @Test fun prefersExactTitleMatch() {
        assertEquals("Night Drive", LocalMediaSearch.bestMatch(tracks, "night drive")?.mediaId)
    }

    @Test fun matchesCyrillicMetadata() {
        assertEquals("Արև", LocalMediaSearch.bestMatch(tracks, "ԱՐԵՎ")?.mediaId)
    }

    @Test fun matchesArmenianUppercaseAlbumWithLigatureExpansion() {
        assertEquals("Արև", LocalMediaSearch.bestMatch(tracks, "ԵՐԵՎԱՆ")?.mediaId)
    }

    @Test fun matchesTokensAcrossMetadataFields() {
        assertEquals("Night Drive", LocalMediaSearch.bestMatch(tracks, "aram road")?.mediaId)
    }

    @Test fun returnsNullWhenNoTrackMatches() {
        assertNull(LocalMediaSearch.bestMatch(tracks, "nonexistent song"))
    }

    @Test fun emptyQuerySelectsFirstLibraryItem() {
        assertEquals("Night Drive", LocalMediaSearch.bestMatch(tracks, "")?.mediaId)
    }
}
