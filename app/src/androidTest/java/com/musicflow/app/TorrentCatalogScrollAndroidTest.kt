package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class TorrentCatalogScrollAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun headerScrollsAwayAndPositionSurvivesPlayerReturn() {
        var player by mutableStateOf(false)
        var search by mutableStateOf("")
        compose.setContent {
            MaterialTheme {
                val state = key(search) { rememberLazyListState() }
                Column(Modifier.size(320.dp, 300.dp)) {
                    Text("Торренты", Modifier.height(40.dp))
                    if (player) {
                        Button(onClick = { player = false }) { Text("К результатам") }
                    } else {
                        TorrentCatalogList(state = state, modifier = Modifier.weight(1f), header = {
                            Text("Поиск по сайту", Modifier.height(80.dp))
                            Text("Фильтры", Modifier.height(70.dp))
                        }) {
                            items(40) { n ->
                                TextButton(onClick = { player = true },
                                    modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                    Text("Раздача " + n)
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Поиск по сайту").assertIsDisplayed()
        compose.onNodeWithTag("torrent-catalog-list").performScrollToIndex(20)
        compose.onNodeWithText("Фильтры").assertDoesNotExist()
        compose.onNodeWithText("Поиск по сайту").assertDoesNotExist()
        compose.onNodeWithText("Торренты").assertIsDisplayed()
        compose.onNodeWithText("Раздача 19").assertIsDisplayed().performClick()
        compose.onNodeWithText("К результатам").performClick()
        compose.onNodeWithText("Раздача 19").assertIsDisplayed()
        compose.runOnIdle { search = "новый запрос" }
        compose.onNodeWithText("Поиск по сайту").assertIsDisplayed()
        compose.onNodeWithText("Фильтры").assertIsDisplayed()
        compose.onNodeWithTag("torrent-catalog-list").performScrollToIndex(40)
        compose.onNodeWithText("Раздача 39").assertIsDisplayed()
    }
}
