package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class EpisodeScrollMemoryTest {
    private val memory = EpisodeScrollMemory()
    private val episodes = (1..120).map { "episode:8:$it" }

    @Test fun startAtPlayingRowUnlessUserHasBrowsedElsewhere() {
        assertEquals(ScrollAnchor(79, 0), memory.resolve("8", episodes, episodes[79]))
        memory.save("8", episodes[15], 47)
        assertEquals(ScrollAnchor(15, 47), memory.resolve("8", episodes, episodes[79]))
        memory.forget("8")
        assertEquals(ScrollAnchor(79, 0), memory.resolve("8", episodes, episodes[79]))
    }

    @Test fun restorePositionByIdentityWhenEarlierEpisodesAppear() {
        memory.save("8", episodes[74], 12)
        assertNull(memory.resolve("8", episodes.take(20), episodes[2]))
        assertEquals(ScrollAnchor(75, 12), memory.resolve("8", listOf("summary") + episodes, episodes[2]))
    }

    @Test fun folderVisitsStayIndependentAndEmptyResultsDontClearTheAnchor() {
        memory.save("A", "two", 15)
        memory.save("B", "one", 9)
        assertNull(memory.resolve("A", emptyList(), null))
        assertEquals(ScrollAnchor(1, 15), memory.resolve("A", listOf("one", "two"), null))
        assertEquals(ScrollAnchor(0, 9), memory.resolve("B", listOf("one", "two"), null))
        assertNull(memory.resolve("C", episodes, null))
    }
}
