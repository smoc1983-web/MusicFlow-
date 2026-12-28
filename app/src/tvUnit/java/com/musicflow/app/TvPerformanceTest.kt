package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TvPerformanceTest {
    @Test fun autoAndPreferenceMigration() {
        for (old in listOf(null, "old", "AUTO")) assertEquals(TvPerformance.AUTO,TvPerformance.read(old))
        for (mode in TvPerformance.entries) assertEquals(mode,TvPerformance.read(mode.name))
        assertTrue(TvPerformance.AUTO.lite(true,4096,256))
        assertTrue(TvPerformance.AUTO.lite(false,2048,256))
        assertTrue(TvPerformance.AUTO.lite(false,4096,128))
        assertFalse(TvPerformance.AUTO.lite(false,0,0))
        assertFalse(TvPerformance.AUTO.lite(false,3072,256))
        assertTrue(TvPerformance.LITE.lite(false,8192,512))
        assertFalse(TvPerformance.STANDARD.lite(true,1024,64))
        assertEquals(TvPage.Settings,TvPage.Performance.backTo(TvPage.Home))
    }
    @Test fun guideRetainsOrderBoundariesDuplicatesAndCase() {
        val current=TvProgramme("Муз","сейчас",5,15)
        val rows=listOf(TvProgramme("МУЗ","ранее",0,10),current,
            TvProgramme("МУЗ","дальше",15,25),TvProgramme("мУз","вечер",25,35),
            TvProgramme("муз","ночь",35,45),TvProgramme("tv","поздно",28800010,28800020))
        val guide=TvGuideIndex(rows)
        assertEquals(current,guide.current("мУЗ",10))
        assertEquals(rows[2],guide.current("Муз",15))
        assertEquals(rows.subList(1,4),guide.next("мУз",10))
        assertTrue(guide.next("TV",10).isEmpty())
        assertNull(guide.current("other",10))
    }
    @Test fun firstMatchAndRelatedPriority() {
        val rows=listOf("a1","b1","b2","b2","a2")
        assertEquals(listOf("b1","a1","a2"),tvRelated(rows,{it.startsWith("b")},{it!="b2"},{it}))
        assertEquals(12,tvRelated((1..5000).toList(),{false},{true},{it.toString()}).size)
        assertEquals(listOf("a1","b1"),tvHistory(rows,listOf("a","c","b")){it.take(1)})
    }
}
