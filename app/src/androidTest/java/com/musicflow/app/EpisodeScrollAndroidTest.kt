package com.musicflow.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EpisodeScrollAndroidTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val open = mutableStateOf(true)

    private fun show(content: @Composable () -> Unit) {
        ui.runOnIdle {
            ui.activity.setContent {
                val palette = musicFlowPalette(MusicFlowStyle.CHRISTMAS_FIREPLACE)
                MaterialTheme(colorScheme = darkColorScheme(primary = palette.accent)) {
                    CompositionLocalProvider(
                        LocalMusicFlowPalette provides palette,
                        LocalDensity provides Density(LocalDensity.current.density, 1.5f)
                    ) { if (open.value) content() }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(450)
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val context = instrumentation.targetContext
        File(context.cacheDir, "torrent-$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        image.recycle()
    }

    private fun reopen() {
        ui.runOnIdle { open.value = false }
        ui.waitForIdle()
        ui.runOnIdle { open.value = true }
        ui.waitForIdle()
    }

    @Test fun torrentFolderAndDismissRememberManualScroll() {
        val files = listOf("Winter", "Spring").flatMapIndexed { season, name ->
            (1..120).map { number ->
                TorrentMediaFile(season * 120 + number, "Series/$name/Chapter-$number.mp4",
                    120000000L, 0L, TorrentMediaKind.VIDEO)
            }
        }
        val browser = TorrentFileBrowserState(files[79])
        var chosen: TorrentMediaFile? = null
        val model = TorrentVideoUi("Перевал", files, 79, null, false, { chosen = it }, {}, {}, {}, null)
        show { TorrentDetails(TorrentSheet.FILES, model, browser) { open.value = false } }
        fun list() = ui.onNodeWithTag("torrent-episodes")
        fun up() { ui.onNodeWithContentDescription("На уровень выше").performClick() }
        ui.onNodeWithText("Chapter-80.mp4").assertIsDisplayed()
        shot("scroll-files")
        list().performTouchInput { swipeUp() }
        ui.waitForIdle()
        list().performScrollToIndex(30)
        ui.onNodeWithText("Chapter-31.mp4").assertIsDisplayed()
        up()
        ui.onNodeWithText("Spring").performClick()
        list().performScrollToIndex(60)
        ui.onNodeWithText("Chapter-61.mp4").assertIsDisplayed()
        up()
        ui.onNodeWithText("Winter").performClick()
        ui.onNodeWithText("Chapter-31.mp4").assertIsDisplayed()
        reopen()
        ui.onNodeWithText("Chapter-31.mp4").assertIsDisplayed()
        ui.onNodeWithText("К текущей").performClick()
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Текущий файл").assertIsDisplayed()
        list().performScrollToIndex(119)
        ui.onNodeWithText("Chapter-120.mp4").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(files[119], chosen) }
    }

    @Test fun cinemaLoadSwitchReopenAndSelectLast() {
        val series = CinemaTvShow(5, "Перевал", "", 16, null)
        val season = mutableIntStateOf(13)
        val memory = EpisodeScrollMemory()
        fun episode(s: Int, n: Int) = CinemaTitle("$s-$n", "test", "Перевал • Глава $n",
            CinemaKind.SERIES, null, "", null, "", null, emptyList(), "",
            seasonNumber = s, episodeNumber = n)
        val playing = episode(13, 80)
        val count = mutableIntStateOf(5)
        var chosen: CinemaTitle? = null
        show {
            val current = season.intValue
            val rows = remember(current, count.intValue) { (1..count.intValue).map { episode(current, it) } }
            CinemaPlayerSeasonsDialog(series, playing, memory, current, rows,
                loading = count.intValue < 120, expected = emptyList(), guideUrl = null,
                auditMessage = "Проверка сезонов", watchedKeys = emptySet(), immersive = false,
                onSeason = { season.intValue = it }, onEpisode = { chosen = it }, onDismiss = { open.value = false })
        }
        fun list() = ui.onNodeWithTag("cinema-episodes")
        ui.onNodeWithText("Сезон 13").assertIsDisplayed()
        ui.runOnIdle { count.intValue = 100 }
        ui.onNodeWithText("Серия 80").assertIsDisplayed()
        ui.onNodeWithText("Текущая серия").assertIsDisplayed()
        shot("scroll-cinema")
        list().performScrollToIndex(33)
        ui.runOnIdle { count.intValue = 120 }
        ui.onNodeWithText("Серия 33").assertIsDisplayed()
        ui.runOnIdle { season.intValue = 14 }
        list().performScrollToIndex(55)
        ui.onNodeWithText("Серия 55").assertIsDisplayed()
        ui.runOnIdle { season.intValue = 13 }
        ui.onNodeWithText("Серия 33").assertIsDisplayed()
        reopen()
        ui.onNodeWithText("Серия 33").assertIsDisplayed()
        ui.onNodeWithText("К текущей").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Серия 80").assertIsDisplayed()
        list().performScrollToIndex(120)
        ui.onNodeWithText("Серия 120").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(120, chosen?.episodeNumber) }
    }
}
