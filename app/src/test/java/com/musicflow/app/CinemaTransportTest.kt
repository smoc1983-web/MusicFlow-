package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class CinemaTransportTest {
    @Test fun relativeButtonsStayInsideTheMovie() {
        assertEquals(0L, CinemaTransport.target(1234, 60000, -5000))
        assertEquals(9000L, CinemaTransport.target(14000, 60000, -5000))
        assertEquals(29000L, CinemaTransport.target(14000, 60000, 15000))
        assertEquals(60000L, CinemaTransport.target(53000, 60000, 15000))
    }

    @Test fun labelsHandleStartLongFilmsAndUnknownLength() {
        assertEquals("00:00", CinemaTransport.time(0))
        assertEquals("00:03", CinemaTransport.time(3999))
        assertEquals("1:32:55", CinemaTransport.time(5575000))
        assertEquals("—:—", CinemaTransport.time(-1))
    }

    @Test fun offlineFilesNeverOfferDownloadsOrRedundantQuality() {
        assertFalse(CinemaTransport.showQuality(true, 1))
        assertFalse(CinemaTransport.showQuality(false, 0))
        assertTrue(CinemaTransport.showQuality(false, 1))
        assertTrue(CinemaTransport.showQuality(true, 2))
        assertFalse(CinemaTransport.canDownload(true, true))
        assertFalse(CinemaTransport.canDownload(false, false))
        assertTrue(CinemaTransport.canDownload(false, true))
    }
}
