package com.musicflow.app

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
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
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val intent = Intent(context, OfficialDownloadActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(OfficialDownloadActivity.TRACK_PATH, "/pages/250896/25089636.shtml")
            .putExtra(OfficialDownloadActivity.TRACK_TITLE, title)
        context.startActivity(intent)
        val deadlineUi = SystemClock.elapsedRealtime() + 50_000L
        var control: androidx.test.uiautomator.UiObject2? = null
        while (SystemClock.elapsedRealtime() < deadlineUi && control == null) {
            control = device.findObject(By.text("Скачать").pkg(context.packageName))
                ?: device.findObject(By.desc("Скачать").pkg(context.packageName))
            if (control == null) Thread.sleep(500L)
        }
        assertNotNull("Official WebView did not expose a visible download action", control)
        val before = java.io.File(context.filesDir, "download-before-click.png")
        device.takeScreenshot(before)
        println("NATIVE_DOWNLOAD_UI controlFound=true")
        control!!.click()
        val offered = device.wait(Until.hasObject(By.text("Скачать файл").pkg(context.packageName)), 40_000L)
        if (!offered) {
            device.takeScreenshot(java.io.File(context.filesDir, "download-after-click.png"))
            device.dumpWindowHierarchy(java.io.File(context.filesDir, "download-after-click.xml"))
            println("NATIVE_DOWNLOAD_UI confirmationMissing; see MusicFlowDownload logcat")
        }
        assertTrue("Browser did not offer verified audio attachment", offered)
        val confirm = device.wait(Until.findObject(By.res(context.packageName, "button1")), 2000L)
            ?: device.findObject(By.res("android", "button1"))
            ?: device.findObject(By.text("Скачать").pkg(context.packageName))
        assertNotNull("Native download confirmation missing", confirm)
        confirm!!.click()
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var id: Long? = null
        try {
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
