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

    @Test fun rememberChoiceOnlyWhenContinuing() {
        var remembered = 0
        var continued = 0
        compose.setContent {
            MaterialTheme {
                TorrentVpnWarning(onCancel = {}, onContinue = { continued++ }, onRemember = { remembered++ })
            }
        }
        compose.onNodeWithText("Не предупреждать в следующий раз").performClick()
        compose.runOnIdle { assertEquals(0, remembered) }
        compose.onNodeWithText("Продолжить").performClick()
        compose.runOnIdle { assertEquals(1, remembered); assertEquals(1, continued) }
    }
    @Test fun preferencesPersistAndCanReset() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val oldVpn = TorrentPreferences.skipVpnWarning(context)
        val oldConsent = TorrentPreferences.hasConsent(context)
        val oldSubtitle = TorrentPreferences.subtitlesEnabled(context)
        try {
            TorrentPreferences.setSkipVpnWarning(context, true)
            TorrentPreferences.setConsent(context, true)
            TorrentPreferences.setSubtitlesEnabled(context, true)
            assertTrue(TorrentPreferences.skipVpnWarning(context))
            assertTrue(TorrentPreferences.hasConsent(context))
            assertTrue(TorrentPreferences.subtitlesEnabled(context))
            TorrentPreferences.setSkipVpnWarning(context, false)
            TorrentPreferences.setConsent(context, false)
            TorrentPreferences.setSubtitlesEnabled(context, false)
            assertFalse(TorrentPreferences.skipVpnWarning(context))
            assertFalse(TorrentPreferences.hasConsent(context))
            assertFalse(TorrentPreferences.subtitlesEnabled(context))
        } finally {
            TorrentPreferences.setSkipVpnWarning(context, oldVpn)
            TorrentPreferences.setConsent(context, oldConsent)
            TorrentPreferences.setSubtitlesEnabled(context, oldSubtitle)
        }
    }
}
