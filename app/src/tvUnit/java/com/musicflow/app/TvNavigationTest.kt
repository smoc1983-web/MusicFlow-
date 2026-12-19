package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class TvNavigationTest {
    @Test fun normalizesProtocolRelativeImagesWithoutAcceptingPrivateUris() {
        assertEquals("https://cdn.example.org/p.jpg", tvImageAddress("  //cdn.example.org/p.jpg "))
        assertEquals("https://cdn.example.org/a.svg", tvImageAddress("https://cdn.example.org/a.svg"))
        for (bad in listOf("file:///private", "content://media/1", "https://user@host/a", "http://example.org/a"))
            assertNull(tvImageAddress(bad))
    }
    @Test fun coverFallbackIsBoundedAndLocalArtStaysLocal() {
        val original = "https://example.org/a.jpg"
        val backup = "https://example.org/b.jpg"
        val local = "content://media/external/audio/albumart/5"
        assertEquals(listOf(original,backup), tvCovers("track", original, backup))
        assertEquals(listOf(original), tvCovers("track", original, original))
        assertEquals(listOf(backup), tvCovers("track", null, backup))
        assertEquals(listOf(local), tvCovers("local:5", local, backup))
        assertTrue(tvCovers("local:6", null, backup).isEmpty())
        assertTrue(tvCovers("radio:5", null, backup).isEmpty())
        for (invalid in listOf("file:///private", "http://host/t", local, "https://a@b/t")) {
            assertTrue(tvCovers("track", invalid, null).isEmpty())
        }
    }
    @Test fun musicMenuHasMobileDestinations() {
        val names = tvMusicPages.map { it.title }
        assertTrue(names.containsAll(listOf("Популярное","Новинки","Подборки","Жанры","Моя музыка","Поиск","ТОП песен","Избранное","История")))
        assertEquals(names.distinct(),names)
    }
    @Test fun armLibrariesOnlyNeedANativeBuildOnTranslatedX86() {
        assertTrue(tvNeedsX86Engine("x86", "/data/app/test/lib/arm"))
        assertTrue(tvNeedsX86Engine("i686", "/data/app/test/lib/arm"))
        assertTrue(tvNeedsX86Engine("x86_64", "/data/app/test/lib/arm64"))
        assertFalse(tvNeedsX86Engine("aarch64", "/data/app/test/lib/arm"))
        assertFalse(tvNeedsX86Engine("aarch64", "/data/app/test/lib/arm64"))
        assertFalse(tvNeedsX86Engine("armv7l", "/data/app/test/lib/arm"))
        assertFalse(tvNeedsX86Engine("x86", "/data/app/test/lib/x86"))
    }

    @Test fun noSeekingLiveAudioOrPastEdges() {
        assertNull(tvSeek(1_000,0,1))
        assertEquals(0L,tvSeek(4_000,60_000,-1))
        assertEquals(25_000L,tvSeek(15_000,60_000,1))
        assertEquals(60_000L,tvSeek(56_000,60_000,1))
    }

    @Test fun backReturnsToSource() {
        assertEquals(TvPage.Chart,TvPage.Queue.backTo(TvPage.Chart))
        assertEquals(TvPage.Settings,TvPage.History.backTo(TvPage.Home))
        assertEquals(TvPage.Home,TvPage.Search.backTo(TvPage.Favorites))
        assertEquals(TvPage.Music,TvPage.Genres.backTo(TvPage.Music))
    }
    @Test fun changingSourcesStopsOnlyThePreviousPlayer() {
        val sources = listOf("music", "radio", "iptv", "movie", "torrent video", "torrent audio")
        for (before in sources) for (after in sources) {
            val stopped = mutableListOf<String>()
            val owner = TvOwner<String> { stopped.add(it) }
            owner.take(before)
            owner.take(after)
            if (before != after) owner.release(before)
            owner.take(after)
            assertEquals(if (before == after) emptyList<String>() else listOf(before), stopped)
        }
    }

    @Test fun originalPreservesPixelsAndNeverCrops() {
        assertEquals(640 to 480, tvOriginal(640,480,1f,1920,1080))
        assertEquals(1440 to 1080, tvOriginal(2880,2160,1f,1920,1080))
        assertEquals(1024 to 576, tvOriginal(720,576,64f/45f,3840,2160))
        assertNull(tvOriginal(0,0,1f,1280,720))
    }

    @Test fun retryIsBoundedEvenWhenMirrorsAlsoFail() {
        val plan = TvRetryPlan()
        assertEquals(1200L,plan.delayMs(true))
        assertEquals(3000L,plan.delayMs(true))
        assertNull(plan.delayMs(true))
        assertTrue(plan.nextSource())
        assertNull(plan.delayMs(false))
        assertTrue(plan.nextSource())
        assertFalse(plan.nextSource())
        assertNull(plan.delayMs(true))
    }

    @Test fun rejectUnrelatedOrAmbiguousMirrors() {
        assertTrue(tvSameChannel("Культура", "42", "Культура HD", "42"))
        assertTrue(tvSameChannel(" Первый ", null, "первый", null))
        assertFalse(tvSameChannel("Первый", "1", "Первый", "2"))
        assertFalse(tvSameChannel("Кино", null, "Кино 2", null))
        assertFalse(tvSameChannel("Без названия", null, "Без названия", null))
    }
}
