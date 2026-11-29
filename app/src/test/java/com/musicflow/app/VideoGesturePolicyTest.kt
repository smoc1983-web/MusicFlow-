package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class VideoGesturePolicyTest {
    @Test fun edgesSelectOnlyVideoControls() {
        assertEquals(VideoEdgeControl.BRIGHTNESS, VideoGesturePolicy.edge(100f, 400f, 1000, 800))
        assertEquals(VideoEdgeControl.VOLUME, VideoGesturePolicy.edge(900f, 400f, 1000, 800))
        assertNull(VideoGesturePolicy.edge(500f, 400f, 1000, 800))
        assertNull(VideoGesturePolicy.edge(100f, 780f, 1000, 800))
    }
    @Test fun onlyVerticalDragPastSlopActivates() {
        assertTrue(VideoGesturePolicy.vertical(5f, -30f, 8f))
        assertFalse(VideoGesturePolicy.vertical(30f, 5f, 8f))
        assertFalse(VideoGesturePolicy.vertical(1f, 3f, 8f))
    }
    @Test fun upIncreasesDownDecreasesAndClamps() {
        assertEquals(.8f, VideoGesturePolicy.level(.5f, 400f, 200f, 1000), .001f)
        assertEquals(.2f, VideoGesturePolicy.level(.5f, 400f, 600f, 1000), .001f)
        assertEquals(1f, VideoGesturePolicy.level(.5f, 800f, 0f, 1000), .001f)
        assertEquals(.02f, VideoGesturePolicy.level(.5f, 0f, 800f, 1000, .02f), .001f)
        assertEquals(0f, VideoGesturePolicy.level(.5f, 0f, 800f, 1000), .001f)
    }
}
