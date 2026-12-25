package com.elantradiagnostic.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Obd2ResponseParserTest {

    @Test
    fun parsesCompactPidBitmapAndHighlightsUsefulPids() {
        val supported = requireNotNull(Obd2ResponseParser.supportedPids("4100BE3EA813"))

        assertTrue(5 in supported)
        assertTrue(12 in supported)
        assertFalse(2 in supported)
        assertTrue(Obd2ResponseParser.describeSupportedPids(supported).contains("Обороты двигателя (010C): поддерживается"))
    }

    @Test
    fun parsesSpacedElmResponseAndEmptyBitmap() {
        val supported = Obd2ResponseParser.supportedPids("\r\n41 00 00 00 00 00\r\n>")

        assertNotNull(supported)
        assertTrue(supported!!.isEmpty())
    }

    @Test
    fun rejectsNoDataAndIncompleteBitmap() {
        assertNull(Obd2ResponseParser.supportedPids("NO DATA"))
        assertNull(Obd2ResponseParser.supportedPids("41 00 BE 3E"))
    }

    @Test
    fun continuationBitIsNotReportedAsADataPid() {
        val supported = requireNotNull(Obd2ResponseParser.supportedPids("4100FFFFFFFF"))

        assertEquals((1..31).toSet(), supported)
        assertFalse(0x20 in supported)
    }

    @Test
    fun decodesSecondRangeWithoutReportingItsBoundaryBitAsPid() {
        assertEquals((0x21..0x3F).toSet(), Obd2ResponseParser.supportedPids("41 20 FF FF FF FF", 0x20))
        assertEquals(0x40, Obd2ResponseParser.nextRangeStart("41 20 00 00 00 01", 0x20))
    }

    @Test
    fun continuationIsReadFromBitmapBoundaryBit() {
        assertEquals(0x20, Obd2ResponseParser.nextRangeStart("41 00 00 00 00 01"))
        assertNull(Obd2ResponseParser.nextRangeStart("41 00 00 00 00 00"))
        assertNull(Obd2ResponseParser.nextRangeStart("NO DATA"))
    }

    @Test
    fun doesNotJoinPartialBitmapBytesAcrossResponseLines() {
        val response = "41 00 BE 3E\r\nA8 13\r\n>"
        assertNull(Obd2ResponseParser.supportedPids(response))
        assertNull(Obd2ResponseParser.nextRangeStart(response))
    }

    @Test
    fun ignoresUnrelatedLinesAndParsesCompleteResponseLine() {
        val response = "SEARCHING...\r\nNO DATA\r\n41 00 BE 3E A8 13\r\n>"
        val supported = requireNotNull(Obd2ResponseParser.supportedPids(response))
        assertTrue(5 in supported)
        assertTrue(12 in supported)
    }

    @Test
    fun finalStandardRangeDoesNotExposeReservedPid100OrContinue() {
        assertEquals((0xE1..0xFF).toSet(), Obd2ResponseParser.supportedPids("41 E0 FF FF FF FF", 0xE0))
        assertNull(Obd2ResponseParser.nextRangeStart("41 E0 FF FF FF FF", 0xE0))
    }

    @Test
    fun rejectsMismatchedRangeHeaderAndInvalidBase() {
        assertNull(Obd2ResponseParser.supportedPids("41 00 FF FF FF FF", 0x20))
        try {
            Obd2ResponseParser.supportedPids("4100FFFFFFFF", 0x10)
            throw AssertionError("Expected invalid range to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: only standardized 0x20-aligned support ranges are accepted.
        }
    }
}
