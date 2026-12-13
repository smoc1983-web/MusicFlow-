package com.musicflow.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VinylArtworkAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyRecordMovesAndPauseKeepsLastFrame() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val cover = instrumentation.context.assets.open("vinyl-cover.jpg").use {
            BitmapPainter(BitmapFactory.decodeStream(it).asImageBitmap())
        }
        val angle = mutableFloatStateOf(0f)
        val clock = VinylMotion()
        compose.setContent {
            Box(Modifier.testTag("vinyl").background(Color(0xFF101118)).padding(24.dp)) {
                VinylSleeve(cover, angle, 194.dp, "Обложка")
            }
        }
        fun capture(nanos: Long): Bitmap {
            compose.runOnIdle { angle.floatValue = clock.frame(nanos) }
            return compose.onNodeWithTag("vinyl").captureToImage().asAndroidBitmap()
        }
        val start = capture(0L)
        val turn = capture(1_000_000_000L)
        fun changes(x: IntRange) = x.sumOf { col ->
            (0 until start.height step 4).count { row -> start.getPixel(col, row) != turn.getPixel(col, row) }
        }
        assertTrue("Sleeve moved", changes(start.width / 8..start.width / 2) == 0)
        assertTrue("Record stayed still", changes(start.width * 2 / 3..start.width * 9 / 10) > 100)
        clock.pause()
        assertTrue("Paused image changed", turn.sameAs(capture(9_000_000_000L)))

        if (InstrumentationRegistry.getArguments().getString("vinylFrames") == "true") {
            val file = File(instrumentation.targetContext.cacheDir, "vinyl.zip")
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                repeat(120) { i ->
                    val frame = capture(12_000_000_000L + i * 1_000_000_000L / 30)
                    zip.putNextEntry(ZipEntry("frame$i.jpg"))
                    check(frame.compress(Bitmap.CompressFormat.JPEG, 97, zip))
                    zip.closeEntry()
                }
            }
        }
    }
}
