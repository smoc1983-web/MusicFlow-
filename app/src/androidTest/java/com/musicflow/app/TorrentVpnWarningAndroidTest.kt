package com.musicflow.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TorrentVpnWarningAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancelDoesNotEnterTorrentMode() {
        var continued = 0
        var cancelled = 0
        compose.setContent {
            MaterialTheme {
                var visible by remember { mutableStateOf(true) }
                if (visible) TorrentVpnWarning(
                    onCancel = { cancelled++; visible = false },
                    onContinue = { continued++; visible = false }
                )
            }
        }
        compose.onNodeWithText("TORRENT — внимание").assertIsDisplayed()
        compose.onNodeWithText("Для воспроизведения торрентов может потребоваться VPN.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("музыка и фильмы из обычных источников могут не работать", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Отмена").performClick()
        compose.onNodeWithText("TORRENT — внимание").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, continued); assertEquals(1, cancelled) }
    }

    @Test fun confirmationEntersTorrentMode() {
        var continued = 0
        compose.setContent {
            MaterialTheme {
                var visible by remember { mutableStateOf(true) }
                if (visible) TorrentVpnWarning(
                    onCancel = { visible = false },
                    onContinue = { continued++; visible = false }
                )
            }
        }
        compose.onNodeWithText("Продолжить").performClick()
        compose.onNodeWithText("TORRENT — внимание").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, continued) }
    }
}
