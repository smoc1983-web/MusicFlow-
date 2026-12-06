package com.musicflow.app
import org.junit.Assert.*
import org.junit.Test
class MusicFlowPrimaryNavigationTest {
    @Test fun allFivePrimaryDestinationsAreDistinctAndTvIsPreserved() {
        assertEquals(listOf("Музыка", "Радио", "Кино", "ТВ", "Торренты"), musicFlowPrimarySections.map { it.second })
        assertEquals(5, musicFlowPrimarySections.map { it.first }.distinct().size)
        assertEquals(1f, musicFlowPalette(MusicFlowStyle.OBSIDIAN_GLASS).surface.alpha)
    }
}
