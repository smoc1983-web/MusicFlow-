package com.musicflow.app

import android.app.DownloadManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Separate transfer control, never a substitute for the failing Zaycev acceptance.
 * Public domain source: https://commons.wikimedia.org/wiki/File:Moonlight_Sonata.ogg */
@RunWith(AndroidJUnit4::class)
class PublicDomainAudioTransferTest {
    @Test fun publicDomainFileActuallySaves() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val url = "https://upload.wikimedia.org/wikipedia/commons/d/d0/Moonlight_Sonata.ogg"
        val title = "MusicFlow public domain control " + SystemClock.elapsedRealtime()
        val choice = MusicDownloadChoicePolicy.eligible(url, "Openverse · PDM")!!
        val info = DirectFileSizeInspector.inspect(url)
        assertTrue("Public-domain file must be verified", TrackDownloadOfferPolicy.offered(choice, info, true))
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var id: Long? = null
        try {
            assertTrue(MediaDownloads.enqueue(context, url, title, DownloadMediaKind.MUSIC) is DownloadPlanResult.Accepted)
            val deadline = SystemClock.elapsedRealtime() + 90_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                manager.query(DownloadManager.Query()).use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) != title) continue
                        id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                        val state = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        if (state == DownloadManager.STATUS_FAILED) fail("DownloadManager reason=" +
                            cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                        if (state == DownloadManager.STATUS_SUCCESSFUL) {
                            val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            assertEquals(info.bytes ?: -1L, bytes)
                            assertTrue(bytes > 0)
                            manager.openDownloadedFile(id!!).use { file ->
                                assertEquals(bytes, file.statSize)
                            }
                            println("PUBLIC_DOMAIN_TRANSFER_COMPLETE bytes=" + bytes)
                            return
                        }
                    }
                }
                Thread.sleep(500)
            }
            fail("Public-domain download did not complete")
        } finally {
            id?.let { MediaDownloads.cancel(context, it) }
        }
    }
}
