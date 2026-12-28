package com.musicflow.app

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import okhttp3.mockwebserver.MockResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockWebServer
import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.cancel

class TelevisionAndroidTest {
    @Test fun performanceRemote() {
        val prefs = app.getSharedPreferences("musicflow",0)
        val theme = prefs.getString("ui_theme",null)
        val initial = TvPerformance.read(prefs.getString(TvPerformance.KEY,null))
        fun enter() {
            ui.onNodeWithTag("rail-Settings").performSemanticsAction(SemanticsActions.RequestFocus)
            device.pressDPadCenter()
            focusText("Производительность")
            device.pressDPadCenter()
            ui.waitForIdle()
        }
        enter()
        ui.onNodeWithTag("performance-" + initial.name).assertIsFocused()
        for (option in listOf(TvPerformance.AUTO,TvPerformance.LITE,TvPerformance.STANDARD,initial)) {
            ui.onNodeWithTag("performance-" + option.name).performSemanticsAction(SemanticsActions.RequestFocus)
            device.pressDPadCenter()
            await { prefs.getString(TvPerformance.KEY,null) == option.name }
            ui.waitForIdle()
            val active = if (TvPerformanceState(app).lite) "Активен Lite" else "Активен стандартный режим"
            ui.onNodeWithText(active).assertIsDisplayed()
            assertEquals(theme,prefs.getString("ui_theme",null))
            device.pressBack()
            ui.waitForIdle()
            ui.onNodeWithText("Производительность").assertIsFocused()
            device.pressDPadCenter()
            ui.waitForIdle()
            ui.onNodeWithTag("performance-" + option.name).assertIsFocused()
        }
    }

    @Test fun musicAndThemes() {
        ui.onNodeWithTag("rail-Music").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        ui.onNodeWithText("ТОП песен").assertIsFocused()
        device.pressDPadRight()
        ui.onNodeWithText("Жанры").assertIsFocused()
        for (name in listOf("Подборки","Новинки","Популярное","Эквалайзер","Таймер сна")) {
            ui.onNodeWithText(name).assertIsDisplayed()
        }
        capture("music")
        device.pressBack()
        ui.onNodeWithTag("rail-Settings").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        focusText("Оформление")
        device.pressDPadCenter()
        val prefs = app.getSharedPreferences("musicflow",0)
        val old = MusicFlowStyle.fromSaved(prefs.getString("ui_theme",null))
        for (style in MusicFlowStyle.entries + old) {
            focusText(style.title)
            device.pressDPadCenter()
            await { prefs.getString("ui_theme",null) == style.name }
            ui.waitForIdle()
            if (style == MusicFlowStyle.EMERALD_FLOW) capture("themes")
        }
        device.pressBack()
        ui.onNodeWithText("Оформление").assertIsFocused()
        focusText("Обновления MusicFlow TV")
        device.pressDPadCenter()
        textAppears("Проверить обновления")
    }

    private fun waitForPicture(tag: String) {
        ui.waitUntil(10000) { ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag(tag).assertIsDisplayed()
    }

    @Test fun galleryRendersAllThemesAndFocusDoesNotApply() {
        val prefs = app.getSharedPreferences("musicflow",0)
        val old = MusicFlowStyle.fromSaved(prefs.getString("ui_theme",null))
        fun rail(page: TvPage) {
            ui.onNodeWithTag("rail-" + page.name).performSemanticsAction(SemanticsActions.RequestFocus)
            device.pressDPadCenter()
            ui.waitForIdle()
            ui.onNodeWithTag("section-" + page.name).assertIsDisplayed()
        }
        assertEquals(6,MusicFlowStyle.entries.map { it.scene }.toSet().size)
        for (style in MusicFlowStyle.entries + old) {
            rail(TvPage.Settings)
            focusText("Оформление")
            device.pressDPadCenter()
            ui.waitForIdle()
            val before = prefs.getString("ui_theme",null)
            focusText(style.title)
            waitForPicture("tv-preview-" + style.scene)
            assertEquals(before,prefs.getString("ui_theme",null))
            device.pressDPadCenter()
            await { prefs.getString("ui_theme",null) == style.name }
            waitForPicture("tv-scene-" + style.scene)
            rail(TvPage.Home)
            waitForPicture("tv-scene-" + style.scene)
            ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
            capture("gallery-" + style.scene)
        }
    }

    @Test fun missingAudioReachesClipOnceAndSkipsSafely() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
        val audio = java.util.concurrent.atomic.AtomicInteger()
        val clips = java.util.concurrent.atomic.AtomicInteger()
        val file = videoFile()
        val songs = TvSongLookup(scope) { _,_ -> audio.incrementAndGet() }
        val uri = ChartPlaylistQueue.uri(TopSong("Song","Artist",0))
        val failed = MediaItem.Builder().setMediaId("chart:fixture").setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Song").setArtist("Artist")
                .setExtras(android.os.Bundle().apply {
                    putBoolean(MUSIC_CHART_PLAYLIST,true)
                    putString(MUSIC_STREAMS,encodeStreams(listOf(MusicStream("chart:fixture",uri))))
                }).build()).build()
        val next = MediaItem.Builder().setMediaId("local:next").setUri(Uri.fromFile(file)).build()
        val player = ui.runOnUiThread {
            androidx.media3.exoplayer.ExoPlayer.Builder(app)
                .setMediaSourceFactory(musicPlaybackSourceFactory(app,scope,songs)).build()
        }
        try {
            ui.runOnUiThread {
                player.addListener(MusicPlaybackRecovery(player,scope,app,songs) { _,_,_ ->
                    clips.incrementAndGet()
                    null
                })
                player.setMediaItems(listOf(failed,next))
                player.prepare()
                player.play()
            }
            await { player.currentMediaItemIndex == 1 && player.isPlaying }
            assertEquals(1,audio.get())
            assertEquals(1,clips.get())
        } finally {
            ui.runOnUiThread { player.release() }
            scope.cancel()
            file.delete()
        }
    }

    @Test fun measureMusicStartupOnThrottledConnection() {
        val server = MockWebServer()
        server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
        // Avoid MockWebServer.url() doing reverse DNS on the player's main thread.
        val audio = MediaItem.fromUri("http://127.0.0.1:${server.port}/test.wav")
        val n = 16000 * 15
        val wav = ByteBuffer.allocate(n+44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(n+36); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(n)
        }.array()
        fun startup(tv: Boolean): Long {
            server.enqueue(MockResponse().setHeader("Content-Type","audio/wav")
                .setBody(okio.Buffer().write(wav)).throttleBody(8000,250,TimeUnit.MILLISECONDS))
            val player = ui.runOnUiThread {
                androidx.media3.exoplayer.ExoPlayer.Builder(app)
                    .setLoadControl(musicLoadControl(tv)).build()
            }
            try {
                val start = SystemClock.elapsedRealtime()
                ui.runOnUiThread {
                    player.setMediaItem(audio)
                    player.prepare()
                    player.play()
                }
                await { player.isPlaying && player.currentPosition > 0L }
                return SystemClock.elapsedRealtime() - start
            } finally { ui.runOnUiThread { player.release() } }
        }
        try {
            val old = startup(false)
            val updated = startup(true)
            File(app.cacheDir,"tv-timing.txt").writeText("WAV 32 kB/s, ms: old=$old updated=$updated\n")
            assertTrue("old=$old updated=$updated", updated < old)
        } finally { server.shutdown() }
    }

    @Test fun tvArtworkAndRetry() {
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        val musicAttempts = java.util.concurrent.atomic.AtomicInteger()
        val missing = java.util.concurrent.atomic.AtomicInteger()
        val picture = java.io.ByteArrayOutputStream().also { out ->
            android.graphics.Bitmap.createBitmap(64,64,android.graphics.Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.CYAN)
                compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)
                recycle()
            }
        }.toByteArray()
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val error = when {
                path == "/film" && attempts.incrementAndGet() == 1 -> 503
                path == "/gone" -> { missing.incrementAndGet(); 404 }
                else -> 200
            }
            val bytes = if (path == "/music" && musicAttempts.incrementAndGet() == 1)
                "not a picture".toByteArray()
            else if (path == "/tv.svg")
                """<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64"><circle cx="32" cy="32" r="31" fill="#ffcc22"/></svg>""".toByteArray()
                else picture
            val mime = if (path == "/tv.svg") "image/svg+xml" else "image/png"
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(error).message("fixture").body(bytes.toResponseBody(mime.toMediaType())).build()
        }.build()
        val loader = tvImageLoader(app,client)
        val source = "https://cdn.example.org"
        val revision = System.nanoTime()
        val first = mutableStateOf(true)
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalTvImages provides loader) {
                    Row {
                        if (first.value) TvCover("song","Artist","Title","$source/music?v=$revision",80.dp)
                        else TvCover("local:other","","Other",null,80.dp)
                        CinemaPoster("$source/film?v=$revision",Modifier.size(80.dp))
                        CinemaPoster("$source/gone?v=$revision",Modifier.size(80.dp),"$source/alternative")
                        RadioStationArtwork("Radio","$source/radio",Modifier.size(80.dp))
                        TvLogo(TvChannel("1","TV","Test","$source/tv.svg",""),80.dp)
                        TorrentCover(null,picture,Modifier.size(80.dp))
                    }
                }
            }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithTag("tv-art-ready").fetchSemanticsNodes().size == 4 &&
            ui.onAllNodesWithTag("tv-cover-ready").fetchSemanticsNodes().size == 1 }
        ui.onNodeWithTag("tv-cover-ready").assertIsDisplayed()
        ui.onNodeWithContentDescription("Обложка торрента").assertIsDisplayed()
        assertEquals(2,attempts.get())
        assertEquals(2,musicAttempts.get())
        assertEquals(1,missing.get())
        assertTrue((TvImageHealth.totals.value[TvArt.Movies]?.shown ?: 0) >= 2)
        capture("artwork")
        ui.runOnIdle { first.value = false }
        ui.onNodeWithTag("tv-cover-ready").assertDoesNotExist()
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext
    private fun capture(name: String) {
        SystemClock.sleep(350)
        assertTrue(device.takeScreenshot(File(app.cacheDir,"tv-$name.png")))
    }
    private fun await(check: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 20000
        while (SystemClock.elapsedRealtime() < end) {
            if (ui.runOnUiThread(check)) return
            SystemClock.sleep(100)
        }
        assertTrue(ui.runOnUiThread(check))
    }
    @Test fun armPackageExplainsIncompatibleX86Bridge() {
        ui.waitForIdle()
        ui.onAllNodesWithText("Торренты").onFirst().performClick()
        ui.onNodeWithText("для x86", substring = true).assertIsDisplayed()
        capture("compatibility")
        device.pressBack()
        ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
    }

    @Test fun compressedEngineReadsPrivateVideo() {
        val expected = instrumentation.context.assets.open("cinema-single.mp4").use { it.readBytes() }
        TorrentVideoFixture(series = false).use { fixture ->
            fixture.share()
            val catalog = fixture.catalog
            GoTorrentPlaybackSession.start(app.cacheDir, catalog, catalog.files.single(), localOnly = true).use { session ->
                val data = ByteArray(expected.size)
                var position = 0
                while (position < data.size) {
                    val read = session.read(position.toLong(), data, position, data.size - position)
                    assertTrue(read > 0)
                    position += read
                }
                assertArrayEquals(expected, data)
            }
        }
    }

    @Test fun remoteAndMediaSession() {
        assertTrue(app.packageManager.hasSystemFeature("android.software.leanback"))
        ui.waitForIdle()
        capture("home")
        ui.onNodeWithText("Открыть чарт").assertIsFocused()
        device.pressDPadCenter()
        ui.waitForIdle()
        ui.onNodeWithText("Россия  ·  За неделю").assertIsDisplayed()
        ui.waitUntil(timeoutMillis = 18000) {
            ui.onAllNodesWithText("Загружаем чарт…").fetchSemanticsNodes().isEmpty()
        }
        capture("chart")
        device.pressBack()
        ui.waitForIdle()
        device.pressDPadRight()
        ui.onNodeWithText("Жанры").assertIsFocused()
        device.pressDPadCenter()
        ui.onNodeWithText("Поп").assertIsDisplayed()
        device.pressBack()
        ui.onNodeWithText("Моя музыка").assertIsDisplayed()
        device.pressBack()
        ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
        val file = File(app.cacheDir,"tv.wav")
        val n = 16000 * 60
        file.writeBytes(ByteBuffer.allocate(n+44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(n+36); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(n)
            repeat(n/2) { putShort((if (it%32 < 16) 500 else -500).toShort()) }
        }.array())
        val future = ui.runOnUiThread {
            MediaController.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
        }
        val controller = future.get(15,TimeUnit.SECONDS)
        try {
            // The vinyl has a continuous frame clock while audio plays. Drive
            // Compose explicitly and wait on the real MediaSession separately.
            ui.mainClock.autoAdvance = false
            fun frames() {
                ui.mainClock.advanceTimeBy(300)
                ui.waitForIdle()
            }
            ui.runOnUiThread {
                controller.setMediaItem(MediaItem.Builder().setMediaId("local:tv")
                    .setUri(Uri.fromFile(file)).setMediaMetadata(MediaMetadata.Builder()
                        .setTitle("Северный свет").setArtist("Тест MusicFlow").build()).build())
                controller.prepare()
                controller.play()
            }
            await { controller.isPlaying && controller.currentPosition > 500 }
            frames()
            ui.onNodeWithText("Северный свет", substring = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            frames()
            device.pressDPadCenter()
            frames()
            capture("player")
            frames()
            ui.onNodeWithContentDescription("Пауза").assertIsFocused()
            device.pressDPadCenter()
            await { !controller.playWhenReady }
            frames()
            val before = ui.runOnUiThread { controller.currentPosition }
            device.pressDPadUp()
            frames()
            device.pressDPadRight()
            await { controller.currentPosition >= before + 9500 }
            frames()
            device.pressDPadDown()
            frames()
            device.pressDPadCenter()
            await { controller.isPlaying }
            // The TV transport issues these MediaSession commands, including
            // when the previous item has not buffered a frame yet.
            ui.runOnUiThread {
                controller.addMediaItems((1..3).map { number ->
                    MediaItem.Builder().setMediaId("local:skip$number").setUri(Uri.fromFile(file)).build()
                })
            }
            await { controller.mediaItemCount == 4 }
            ui.runOnUiThread { repeat(3) { controller.seekToNextMediaItem() } }
            await { controller.currentMediaItem?.mediaId == "local:skip3" && controller.isPlaying }
            ui.runOnUiThread { controller.seekToPreviousMediaItem() }
            await { controller.currentMediaItem?.mediaId == "local:skip2" && controller.isPlaying }
            device.pressBack()
            frames()
            ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
        } finally {
            ui.runOnUiThread { controller.stop(); MediaController.releaseFuture(future) }
            ui.mainClock.advanceTimeBy(350)
            ui.mainClock.autoAdvance = true
            file.delete()
        }
    }

    private fun textAppears(value: String) {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun focusText(value: String) {
        ui.onNodeWithText(value).performSemanticsAction(SemanticsActions.RequestFocus)
        ui.onNodeWithText(value).assertIsFocused()
    }

    @Test fun remoteSectionsAndSearch() {
        TorrentPreferences.setSkipVpnWarning(app,true)
        TorrentPreferences.setConsent(app,true)
        fun imeVisible() = ViewCompat.getRootWindowInsets(ui.activity.window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        for (page in listOf(TvPage.Search, TvPage.Music, TvPage.Radio, TvPage.Cinema,
            TvPage.Channels, TvPage.Favorites, TvPage.Settings, TvPage.Torrents)) {
            ui.onNodeWithTag("rail-" + page.name).performSemanticsAction(SemanticsActions.RequestFocus)
            device.pressDPadCenter()
            ui.waitForIdle()
            ui.onNodeWithTag("section-" + page.name).assertIsDisplayed()
            assertFalse("Unexpected IME in " + page.name, ui.runOnUiThread { imeVisible() })
            if (page == TvPage.Search) {
                ui.onNodeWithTag("tv-search-trigger").assertIsFocused()
                ui.onNode(hasSetTextAction()).assertDoesNotExist()
                device.pressDPadCenter()
                ui.waitForIdle()
                await { imeVisible() }
                ui.onNode(hasSetTextAction()).assertIsFocused()
                capture("keyboard")
                device.pressBack()
                await { !imeVisible() }
                ui.waitUntil(5000) { ui.onAllNodesWithTag("tv-search-trigger").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithTag("section-Search").assertIsDisplayed()
            }
            device.waitForIdle(500)
            device.pressBack()
            try {
                ui.waitUntil(4000) { ui.onAllNodesWithTag("section-Home").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText("Открыть чарт").assertIsDisplayed()
            } catch (failure: Throwable) {
                capture("navigation-error")
                throw AssertionError("Back from " + page.name, failure)
            }
        }
    }

    private fun videoFile(): File = File(app.cacheDir,"tv-fixture.mp4").apply {
        writeBytes(instrumentation.context.assets.open("cinema-single.mp4").use { it.readBytes() })
    }

    @Test fun movieRemoteScaleAndResume() {
        val file = videoFile()
        val key = "tv-movie-test"
        val open = mutableStateOf(true)
        CinemaLabSources.saveProgress(app,key,0L)
        app.getSharedPreferences("tv_video",0).edit().clear().commit()
        ui.runOnIdle {
            ui.activity.setContent {
                MaterialTheme {
                    if (open.value) CinemaNativeInlinePlayer(
                        title = "Последний свет за перевалом · Дорога через северные горы",
                        sourceKey = key, streamUrl = Uri.fromFile(file).toString(), localFile = true,
                        onClose = { open.value = false })
                }
            }
        }
        textAppears("+10 с")
        device.pressDPadCenter()
        textAppears("Играть")
        device.pressDPadRight()
        ui.onNodeWithText("+10 с").assertIsFocused()
        device.pressDPadCenter()
        ui.waitUntil(5000) { ui.onAllNodesWithText("0:1",substring=true).fetchSemanticsNodes().isNotEmpty() }
        capture("movie")
        val audio = requireNotNull(app.getSystemService(android.media.AudioManager::class.java))
        val musicStream = android.media.AudioManager.STREAM_MUSIC
        val volume = audio.getStreamVolume(musicStream)
        device.pressKeyCode(android.view.KeyEvent.KEYCODE_VOLUME_UP)
        SystemClock.sleep(300)
        val after = audio.getStreamVolume(musicStream)
        assertTrue(after >= volume)
        if (after > volume) device.pressKeyCode(android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
        ui.onNodeWithText("Играть").assertIsDisplayed()
        focusText("По размеру экрана")
        device.pressDPadCenter()
        textAppears("Заполнение")
        device.pressDPadRight()
        device.pressDPadCenter()
        textAppears("Играть")
        assertEquals("Fill",app.getSharedPreferences("tv_video",0).getString("scale",null))
        focusText("Заполнение")
        device.pressDPadCenter()
        textAppears("Оригинальный размер")
        ui.mainClock.advanceTimeBy(5500)
        SystemClock.sleep(5300)
        ui.onNodeWithText("Оригинальный размер").assertDoesNotExist()
        ui.onNodeWithText("К каталогу").assertDoesNotExist()
        device.pressDPadUp()
        textAppears("Играть")
        device.pressBack()
        await { !open.value }
        ui.waitForIdle()
        assertTrue(CinemaLabSources.progress(app,key) >= 9500L)
        ui.runOnUiThread { open.value = true }
        textAppears("Продолжить")
        capture("resume")
        device.pressDPadRight()
        device.pressDPadCenter()
        textAppears("Пауза")
        ui.onNodeWithText("Заполнение").assertIsDisplayed()
        device.pressBack()
        await { !open.value }
        file.delete()
    }

    @Test fun cinemaKeepsResultsOnDeniedRefresh() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val shelf = CinemaRutubeShelf("Главная","Фильмы","https://rutube.ru/api/tags/video/1/")
        val film = CinemaTitle("c".repeat(32),"starter-rutube","Северная зима",CinemaKind.MOVIE,
            null,"",null,"Фильмы",null, emptyList(),"Каталог")
        val directory = TvCinemaDirectory(feed = {
            if (calls.incrementAndGet() == 2) throw CinemaHttpStatus(403)
            listOf(shelf)
        }, page = { _,_ -> CinemaRutubePage(listOf(film),null) })
        val cache = File(app.cacheDir,"tv-cinema-home.json")
        cache.delete()
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    MaterialTheme { CinemaLabScreen(Modifier.fillMaxSize(),tvDirectory = directory) }
                }
            }
            textAppears(film.title)
            ui.waitUntil(10000) { cache.length() > 0 }
            ui.onNodeWithContentDescription("Обновить каталог").performClick()
            fun denied() = ui.onAllNodesWithText("403",substring = true).fetchSemanticsNodes().isNotEmpty()
            ui.waitUntil(10000) { denied() }
            ui.onAllNodesWithText(film.title).onFirst().assertExists()
            ui.onNodeWithText("В этой подборке пока нет доступных видео.").assertDoesNotExist()
            focusText("Повторить")
            capture("cached")
            device.pressDPadCenter()
            ui.waitUntil(10000) { calls.get() == 3 && !denied() }
            ui.onAllNodesWithText(film.title).onFirst().assertExists()
        } finally { cache.delete() }
    }

    @Test fun expiredLiveIsRenewedBeforePlaybackAndOnRetry() {
        val server = MockWebServer()
        server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
        val file = videoFile()
        val open = mutableStateOf<TvLiveSession?>(null)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    val live = open.value
                    if (live != null) key(live) {
                        CinemaNativeInlinePlayer(title=live.channel.title,sourceKey="tv:expired",
                            streamUrl=live.channel.streamUrl,tvLive=live,onClose=live.close)
                    }
                }
            }
            server.enqueue(MockResponse().setResponseCode(410))
            for (knownExpired in listOf(true,false)) {
                val path = if (knownExpired) "/expired.mp4?expire=1" else "/gone.mp4"
                val original = TvChannel("1","Россия 24","Тест",null,server.url(path).toString())
                val replacement = original.copy(streamUrl = Uri.fromFile(file).toString())
                val session = TvLiveSession(original,listOf(original),{}, { open.value = null },builtIn = true) {
                    if (calls.incrementAndGet() == 1) emptyList() else listOf(replacement)
                }
                ui.runOnIdle { open.value = session }
                if (knownExpired) {
                    textAppears("Открыть в Смотрим")
                    assertEquals(0,server.requestCount)
                    capture("expired")
                    focusText("Повторить")
                    device.pressDPadCenter()
                }
                textAppears("● В эфире")
                device.pressBack()
                await { open.value == null }
                ui.waitForIdle()
            }
            assertEquals(1,server.requestCount)
            assertEquals(3,calls.get())
        } finally {
            server.shutdown()
            file.delete()
        }
    }

    @Test fun radioToLiveWithBackupAndFinalFailure() {
        val file = videoFile()
        val future = ui.runOnUiThread {
            MediaController.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
        }
        val controller = future.get(15,TimeUnit.SECONDS)
        val server = MockWebServer()
        server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
        try {
            val bad = TvChannel("1","Север","Тест",null,server.url("/missing.mp4").toString(),"north")
            val good = bad.copy(id = "2",streamUrl = Uri.fromFile(file).toString())
            val other = good.copy(id = "3", title = "Юг", epgId = "south")
            val shown = mutableStateOf<TvLiveSession?>(null)
            ui.runOnIdle {
                ui.activity.setContent {
                    MaterialTheme {
                        val live = shown.value
                        if (live == null) TvControl("Каталог") {}
                        else key(live) {
                            CinemaNativeInlinePlayer(title=bad.title,sourceKey="tv:test",
                                streamUrl=bad.streamUrl,tvLive=live,onClose=live.close)
                        }
                    }
                }
            }
            for (id in listOf("local:track","radio:station")) {
                ui.runOnUiThread {
                    controller.setMediaItem(MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(file)).build())
                    controller.prepare()
                    controller.play()
                }
                await { controller.isPlaying && controller.currentMediaItem?.mediaId == id }
            }
            for (backup in listOf(true,false)) {
                if (backup) server.enqueue(MockResponse().setResponseCode(503))
                server.enqueue(MockResponse().setResponseCode(404))
                val channels = if (backup) listOf(bad,other,good) else listOf(bad,other)
                val session = TvLiveSession(bad,channels,{}, { shown.value=null }) { emptyList() }
                ui.runOnUiThread { shown.value = session }
                textAppears("Север")
                await { !controller.isPlaying && controller.mediaItemCount == 0 }
                if (backup) {
                    textAppears("● В эфире")
                    ui.waitUntil(5000) { ui.runOnUiThread { session.status.isBlank() } }
                    capture("live")
                    device.pressBack()
                } else {
                    textAppears("Повторить")
                    capture("failure")
                    focusText("Сменить источник")
                    device.pressDPadCenter()
                }
                await { shown.value == null }
                ui.waitForIdle()
            }
            assertEquals(3,server.requestCount)
        } finally {
            ui.runOnUiThread { MediaController.releaseFuture(future) }
            server.shutdown()
            file.delete()
        }
    }

    @Test fun launcherAtTvResolution() {
        ui.onNodeWithText("Открыть чарт").assertIsDisplayed().assertIsFocused()
        device.pressDPadRight()
        ui.onNodeWithText("Жанры").assertIsDisplayed().assertIsFocused()
        capture("resolution")
    }

    @Test fun musicMovieTorrentAndRadio() {
        val file = videoFile()
        val mode = mutableIntStateOf(0)
        val future = ui.runOnUiThread {
            MediaController.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
        }
        val controller = future.get(15,TimeUnit.SECONDS)
        fun play(id: String) {
            ui.runOnUiThread {
                controller.setMediaItem(MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(file)).build())
                controller.prepare()
                controller.play()
            }
            await { controller.isPlaying && controller.currentMediaItem?.mediaId == id }
        }
        try {
            TorrentVideoFixture(series=false).use { fixture ->
                fixture.share()
                val catalog = fixture.catalog
                val mutex = kotlinx.coroutines.sync.Mutex()
                ui.runOnIdle {
                    ui.activity.setContent {
                        MaterialTheme {
                            when (mode.intValue) {
                                1 -> CinemaNativeInlinePlayer(title="Кино",sourceKey="film-switch",
                                    streamUrl=Uri.fromFile(file).toString(),onClose={ mode.intValue=0 })
                                2 -> TorrentVideoHost(catalog,catalog.files.single(),mutex,
                                    onSelect={}, onCatalog={ mode.intValue=0 }, onDownload=null,
                                    open={ GoTorrentPlaybackSession.start(app.cacheDir,catalog,it,localOnly=true) })
                                else -> TvControl("Каталог") {}
                            }
                        }
                    }
                }
                CinemaLabSources.saveProgress(app,"film-switch",0L)
                play("local:fixture")
                ui.runOnUiThread { mode.intValue=1 }
                textAppears("+10 с")
                await { !controller.isPlaying && controller.mediaItemCount == 0 }
                device.pressBack()
                await { mode.intValue == 0 }
                ui.waitForIdle()
                play("radio:fixture")
                ui.runOnUiThread { mode.intValue=2 }
                ui.waitUntil(20_000) {
                    ui.onAllNodesWithTag("tv-video").fetchSemanticsNodes().isNotEmpty()
                }
                textAppears("+10 с")
                await { !controller.isPlaying && controller.mediaItemCount == 0 }
                capture("torrent")
                device.pressBack()
                await { mode.intValue == 0 }
                ui.waitForIdle()
                play("radio:return")
            }
        } finally {
            ui.runOnUiThread { controller.stop(); controller.clearMediaItems(); MediaController.releaseFuture(future) }
            file.delete()
        }
    }

    // The API 34 TV emulator caps its compositor at 1080p. Render a second,
    // attached Compose tree at actual 3840x2160 pixels, not a rescaled PNG.
    @Test fun renderUhdHome() {
        val width = 3840
        val height = 2160
        val loaded = java.util.concurrent.atomic.AtomicBoolean()
        val host = ui.runOnIdle {
            val view = androidx.compose.ui.platform.ComposeView(ui.activity)
            view.setContent {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(4f)) {
                    MaterialTheme {
                        Box(Modifier.fillMaxSize()) {
                            val style = MusicFlowStyle.OBSIDIAN_GLASS
                            val landscape = rememberTvScene(style)
                            SideEffect { loaded.set(landscape != null) }
                            TvBackdrop(true,style,landscape)
                            Row(Modifier.fillMaxSize()) {
                                TvRail(TvPage.Home, remember { FocusRequester() }) {}
                                Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp)) {
                                    TvClock()
                                    Box(Modifier.weight(1f)) {
                                        TvHome(remember { FocusRequester() }, null) {}
                                    }
                                    androidx.compose.material3.Text("Стрелки   Навигация        ОК   Выбор", color=cream)
                                }
                            }
                        }
                    }
                }
            }
            ui.activity.addContentView(view,android.view.ViewGroup.LayoutParams(width,height))
            view
        }
        ui.waitUntil(10000) { loaded.get() }
        ui.runOnIdle {
            val exact = android.view.View.MeasureSpec.EXACTLY
            host.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,exact),
                android.view.View.MeasureSpec.makeMeasureSpec(height,exact))
            host.layout(0,0,width,height)
            assertEquals(width,host.width)
            assertEquals(height,host.height)
            val frame = android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
            host.draw(android.graphics.Canvas(frame))
            File(app.cacheDir,"tv-uhd.png").outputStream().use {
                assertTrue(frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
            }
            frame.recycle()
            (host.parent as android.view.ViewGroup).removeView(host)
        }
    }
}
