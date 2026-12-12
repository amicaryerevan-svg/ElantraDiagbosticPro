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
        val supported = Obd2ResponseParser.supportedPids("\\r\\n41 00 00 00 00 00\\r\\n>")
        assertNotNull(supported)
        assertTrue(supported!!.isEmpty())
    }

    @Test
    fun rejectsNoDataAndIncompleteBitmap() {
        assertNull(Obd2ResponseParser.supportedPids("NO DATA"))
        assertNull(Obd2ResponseParser.supportedPids("41 00 BE 3E"))
    }

    @Test
    fun continuationFlagIsNotReportedAsSupportedPid() {
        assertTrue(Obd2ResponseParser.supportedPids("410000000001")!!.isEmpty())
        assertEquals(setOf(0x21), Obd2ResponseParser.supportedPids("41 20 80 00 00 01", 0x20))
    }

    @Test
    fun decodesActualPidsAndContinuationSeparately() {
        assertEquals(setOf(0x21), Obd2ResponseParser.supportedPids("41 20 80 00 00 01", 0x20))
        assertEquals("0140", Obd2ResponseParser.nextRangeCommand("41 20 80 00 00 01", 0x20))
    }

    @Test
    fun requestsNextRangeOnlyWhenContinuationBitIsSet() {
        assertEquals("0120", Obd2ResponseParser.nextRangeCommand("410000000001"))
        assertNull(Obd2ResponseParser.nextRangeCommand("410000000000"))
        assertNull(Obd2ResponseParser.nextRangeCommand("NO DATA"))
    }

    @Test
    fun doesNotRequestRangeBeyondStandardPidLimit() {
        assertNull(Obd2ResponseParser.nextRangeCommand("41 E0 00 00 00 01", 0xE0))
    }

    @Test
    fun descriptionDoesNotAssumeTheFirstPidRange() {
        val description = Obd2ResponseParser.describeSupportedPids(setOf(0x21, 0x35))
        assertTrue(description.startsWith("Поддерживаемые стандартные PID: 21, 35"))
        assertFalse(description.contains("PID 01–20"))
    }

    @Test
    fun rejectsBitmapForDifferentRequestedRange() {
        assertNull(Obd2ResponseParser.supportedPids("41 00 FF FF FF FF", 0x20))
    }
}
