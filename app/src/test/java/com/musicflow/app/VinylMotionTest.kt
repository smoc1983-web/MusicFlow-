package com.musicflow.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VinylMotionTest {
    @Test fun oneClockwiseTurnEveryFourSecondsRegardlessOfFrameRate() {
        val record = VinylMotion()
        assertEquals(0f, record.frame(11_000_000_000), 0.001f)
        repeat(100) { record.frame(11_000_000_000 + it * 8_333_333L) }
        assertEquals(90f, record.frame(12_000_000_000), 0.001f)
        assertEquals(0f, record.frame(15_000_000_000), 0.001f)
        assertEquals(45f, record.frame(19_500_000_000), 0.001f)
    }

    @Test fun pauseAndBackgroundTimeDoNotAdvanceTheRecord() {
        val record = VinylMotion()
        record.frame(0)
        val before = record.frame(1_500_000_000)
        record.pause()
        assertEquals(before, record.frame(90_000_000_000), 0.001f)
        assertEquals(225f, record.frame(91_000_000_000), 0.001f)
    }
}
