package com.elantradiagnostic.pro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumArtworkLoaderTest {

    @Test
    fun artworkUsesModernThumbnailApiFromAndroid10() {
        assertFalse(AlbumArtworkLoader.supports(28, 42L))
        assertTrue(AlbumArtworkLoader.supports(29, 42L))
        assertTrue(AlbumArtworkLoader.supports(35, 42L))
    }

    @Test
    fun artworkIsSkippedForMissingOrInvalidAlbumIds() {
        assertFalse(AlbumArtworkLoader.supports(35, 0L))
        assertFalse(AlbumArtworkLoader.supports(35, -1L))
        assertFalse(AlbumArtworkLoader.supports(28, 0L))
    }

    @Test
    fun artworkPayloadLimitsRemainSmallEnoughForCarMetadata() {
        assertTrue(AlbumArtworkLoader.ARTWORK_SIZE_PX <= 512)
        assertTrue(AlbumArtworkLoader.MAX_ARTWORK_BYTES <= 512 * 1024)
        assertTrue(AlbumArtworkLoader.MAX_CACHED_ALBUMS <= 32)
    }
}
