package com.musicflow.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SearchHistoryAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun store(section: SearchSection) = SearchHistoryStore(context, section)
    private fun openHistory() {
        ui.onNodeWithContentDescription("История поиска").performClick()
        ui.onNodeWithText("История поиска").assertIsDisplayed()
    }
    private fun shot() {
        ui.waitForIdle()
        SystemClock.sleep(500)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "search-history.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        image.recycle()
    }

    @Test fun musicHomeAndSearchShareRecentQueriesAfterRecreation() {
        val music = store(SearchSection.MUSIC)
        music.clear()
        music.record("Кино — Группа крови")
        music.record("Daft Punk")
        music.record("Земфира")
        ui.onNode(hasSetTextAction()).performTextInput("Depeche Mode")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.waitForIdle()
        assertEquals("Depeche Mode", music.read().first())
        ui.activityRule.scenario.recreate()
        openHistory()
        ui.onNodeWithText("Depeche Mode").assertIsDisplayed()
        shot()
        ui.onNodeWithText("Daft Punk").performClick()
        ui.onNode(hasSetTextAction() and hasText("Daft Punk")).assertIsDisplayed()
        assertEquals(listOf("Daft Punk", "Depeche Mode", "Земфира", "Кино — Группа крови"), music.read())
        openHistory()
        ui.onNodeWithContentDescription("Удалить запрос Земфира").performClick()
        ui.onNodeWithText("Земфира").assertDoesNotExist()
        ui.onNodeWithText("Очистить").performClick()
        ui.onNodeWithText("Отмена").performClick()
        assertEquals(3, music.read().size)
        ui.onNodeWithText("Очистить").performClick()
        ui.onNodeWithText("Удалить все").performClick()
        ui.onNodeWithText("Здесь появятся ваши последние запросы.").assertIsDisplayed()
        assertTrue(store(SearchSection.MUSIC).read().isEmpty())
    }

    @Test fun cinemaFinalEditIsIsolatedFromRadioAndStaysDeleted() {
        val cinema = store(SearchSection.CINEMA)
        cinema.clear()
        val radio = store(SearchSection.RADIO)
        radio.clear()
        radio.record("Джаз")
        ui.onNodeWithText("Кино").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Свет")
        ui.onNode(hasSetTextAction()).performTextReplacement("Свет за перевалом")
        ui.onNode(hasSetTextAction()).performImeAction()
        openHistory()
        assertEquals(listOf("Свет за перевалом"), cinema.read())
        ui.onNodeWithText("Джаз").assertDoesNotExist()
        ui.onNodeWithContentDescription("Удалить запрос Свет за перевалом").performClick()
        ui.onNodeWithText("Закрыть").performClick()
        ui.onNodeWithText("Радио").performClick()
        openHistory()
        ui.onNodeWithText("Джаз").performClick()
        ui.onNode(hasSetTextAction() and hasText("Джаз")).assertIsDisplayed()
        assertTrue(cinema.read().isEmpty())
    }

    @Test fun everySectionUsesItsOwnStorageKey() {
        for (section in SearchSection.entries) {
            store(section).clear()
            store(section).record(section.label)
        }
        store(SearchSection.TORRENTS).clear()
        for (section in SearchSection.entries) {
            val expected = if (section == SearchSection.TORRENTS) emptyList() else listOf(section.label)
            assertEquals(expected, store(section).read())
            store(section).clear()
        }
    }
}
