package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class ChartClipPolicyTest {
    @Test fun upgradeDoesNotProbeVideoUnlessExplicitlyRequested() {
        for (saved in listOf(null,"unknown","MANUAL")) {
            val mode = ChartClipPolicy.read(saved, tv = false)
            assertFalse(mode.automatic)
            assertTrue(mode.canRequest)
        }
    }

    @Test fun onlyAutomaticModeStartsVideoOnMissingAudio() {
        assertTrue(ChartClipPolicy.read("AUTO",false).automatic)
        assertFalse(ChartClipPolicy.read("AUDIO",false).canRequest)
        assertFalse(ChartClipPolicy.read("AUDIO",false).automatic)
        assertTrue(ChartClipPolicy.read(null, true).automatic)
        assertTrue(ChartClipPolicy.read("unknown", true).automatic)
        assertFalse(ChartClipPolicy.read("MANUAL", true).automatic)
        assertTrue(ChartClipPolicy.read("MANUAL", true).canRequest)
        assertFalse(ChartClipPolicy.read("AUDIO", true).canRequest)
    }

    @Test fun bufferIsClippedToCurrentRecordingAndHiddenForLocalAndLive() {
        assertEquals(0.65f,musicBufferFraction(650,1000,200,false,false),0.001f)
        assertEquals(1f,musicBufferFraction(1200,1000,100,false,false))
        assertEquals(0f,musicBufferFraction(300,1000,500,false,false))
        assertEquals(0f,musicBufferFraction(650,1000,200,true,false))
        assertEquals(0f,musicBufferFraction(650,1000,200,false,true))
        assertEquals(0f,musicBufferFraction(650,-1,200,false,false))
    }
}
