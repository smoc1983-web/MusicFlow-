package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class DirectTransferInfoTest {
    @Test fun advertisedByteRangesAreNotProofOfResume() {
        val info = DirectTransferInfo.fromHeaders(200, 1000L, "audio/mpeg", "bytes", "\"v1\"", null)
        assertEquals(1000L, info.bytes)
        assertEquals(DirectRangeSupport.ADVERTISED, info.rangeSupport)
        assertTrue(info.hasValidator)
    }

    @Test fun absentOrDeniedRangesAreDistinct() {
        assertEquals(DirectRangeSupport.UNKNOWN, DirectTransferInfo.fromHeaders(200, -1L, null, null, null, null).rangeSupport)
        assertEquals(DirectRangeSupport.UNSUPPORTED, DirectTransferInfo.fromHeaders(200, 5L, "audio/mpeg", "none", null, null).rangeSupport)
    }

    @Test fun unsuccessfulHeadDoesNotPretendFileIsAvailable() {
        val info = DirectTransferInfo.fromHeaders(403, 250L, "text/html", "bytes", "tag", null)
        assertNull(info.bytes)
        assertEquals(403, info.status)
        assertEquals(DirectRangeSupport.UNKNOWN, info.rangeSupport)
        assertFalse(info.hasValidator)
    }

    @Test fun weakTagDoesNotQualifyAsStrongValidator() {
        assertFalse(DirectTransferInfo.fromHeaders(200, 1L, "audio/mpeg", "bytes", "W/\"1\"", null).hasValidator)
        assertTrue(DirectTransferInfo.fromHeaders(200, 1L, "audio/mpeg", "bytes", null, "Sat, 28 Nov 2026 12:00:00 GMT").hasValidator)
    }
}
