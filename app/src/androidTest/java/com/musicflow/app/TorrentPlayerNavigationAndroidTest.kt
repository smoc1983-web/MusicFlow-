package com.musicflow.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals

class TorrentPlayerNavigationAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun previousNextAndListControls() {
        var current by mutableIntStateOf(0)
        var listOpened = false
        compose.setContent {
            MaterialTheme {
                TorrentPlayerTrackControls(TorrentPlayerNavigation(
                    index = current, count = 3,
                    onPrevious = if (current > 0) ({ current-- }) else null,
                    onNext = if (current < 2) ({ current++ }) else null,
                    onList = { listOpened = true }, onEnded = null))
            }
        }
        compose.onNodeWithContentDescription("Предыдущий файл").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Следующий файл").performClick()
        compose.onNodeWithText(" 2/3").assertExists()
        compose.onNodeWithContentDescription("Следующий файл").performClick()
        compose.onNodeWithContentDescription("Следующий файл").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Предыдущий файл").performClick()
        compose.onNodeWithContentDescription("Список файлов").performClick()
        compose.runOnIdle { assertEquals(1, current); assertEquals(true, listOpened) }
    }
}
