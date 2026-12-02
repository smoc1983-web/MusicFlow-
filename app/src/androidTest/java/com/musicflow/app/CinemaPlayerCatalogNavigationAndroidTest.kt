package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class CinemaPlayerCatalogNavigationAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun smallViewportReturnsToScrollableCatalogAndReopensPlayer() {
        compose.setContent {
            MaterialTheme {
                var expanded by remember { mutableStateOf(true) }
                var playing by remember { mutableStateOf(true) }
                val listState = rememberLazyListState()
                // Constrain the actual player/shell to a short phone viewport.
                CinemaPlayerCatalogLayout(
                    modifier = Modifier.size(width = 320.dp, height = 300.dp),
                    playerExpanded = playing && expanded,
                    player = {
                        if (playing) CinemaNativeInlinePlayer(
                            title = "Тестовый фильм",
                            sourceKey = "navigation-test",
                            streamUrl = "file:///nonexistent-cinema-navigation-test.mp4",
                            expanded = expanded,
                            modifier = if (expanded) Modifier.weight(1f) else Modifier,
                            onExpandedChange = { expanded = it },
                            onClose = { playing = false }
                        )
                    },
                    catalog = {
                        LazyColumn(Modifier.weight(1f).testTag("catalog"), state = listState) {
                            item { Text("Главная • Фильмы • Сериалы", Modifier.height(60.dp)) }
                            items(30) { n -> Text("Фильм " + n, Modifier.height(56.dp)) }
                        }
                    }
                )
            }
        }
        compose.onNodeWithText("К каталогу").assertIsDisplayed().performClick()
        compose.onNodeWithTag("catalog").assertIsDisplayed().performScrollToIndex(20)
        compose.onNodeWithText("Фильм 19").assertIsDisplayed()
        compose.onNodeWithContentDescription("Открыть плеер").performClick()
        compose.onNodeWithText("К каталогу").assertIsDisplayed().performClick()
        compose.onNodeWithText("Фильм 19").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть плеер").performClick()
        compose.onNodeWithTag("catalog").assertIsDisplayed().performScrollToIndex(30)
        compose.onNodeWithText("Фильм 29").assertIsDisplayed()
    }
}
