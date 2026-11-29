package com.musicflow.app

import android.app.DownloadManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real acceptance gate. No player URL and no synthetic success. */
@RunWith(AndroidJUnit4::class)
class OfficialMusicDownloadEmulatorTest {
    @Test fun publishedTrackDownloadMustActuallyComplete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val title = "MusicFlow official download acceptance " + SystemClock.elapsedRealtime()
        val choices = OfficialTrackPage.findDownloads("/pages/250896/25089636.shtml")
        assertTrue("Selected track has no explicit public download link", choices.isNotEmpty())
        val chosen = choices.firstOrNull { choice ->
            runCatching {
                TrackDownloadOfferPolicy.offered(choice, DirectFileSizeInspector.inspect(choice.url),
                    explicitDownload = true)
            }.getOrDefault(false)
        }
        assertNotNull("No verified downloadable audio file for selected track", chosen)
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var id: Long? = null
        try {
            assertTrue(MediaDownloads.enqueue(context, chosen!!.url, title, DownloadMediaKind.MUSIC)
                is DownloadPlanResult.Accepted)
            val deadline = SystemClock.elapsedRealtime() + 90_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                manager.query(DownloadManager.Query()).use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) != title) continue
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        val state = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        if (state == DownloadManager.STATUS_FAILED) {
                            fail("DownloadManager reason=" + cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                        }
                        if (state == DownloadManager.STATUS_SUCCESSFUL) {
                            val size = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                            assertTrue("Saved file is empty", size > 0)
                            assertEquals(size, cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
                            manager.openDownloadedFile(id!!).use { file ->
                                assertTrue("Saved audio unreadable", file.statSize > 0)
                            }
                            println("NATIVE_AUDIO_DOWNLOAD_COMPLETE bytes=" + size)
                            return
                        }
                    }
                }
                Thread.sleep(500L)
            }
            fail("Actual download never completed")
        } finally {
            id?.let { MediaDownloads.cancel(context, it) }
        }
    }
}
