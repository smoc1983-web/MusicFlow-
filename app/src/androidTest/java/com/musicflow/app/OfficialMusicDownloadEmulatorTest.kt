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
        val deadlineUi = SystemClock.elapsedRealtime() + 75_000L
        var offered = false
        // Unlike the old test, confirm that the intended page control is
        // actually hit-testable; accessibility can expose elements under a modal.
        while (SystemClock.elapsedRealtime() < deadlineUi && !offered) {
            offered = device.hasObject(By.text("Скачать файл").pkg(context.packageName))
            if (offered) break
            val latch = java.util.concurrent.CountDownLatch(1)
            var point: android.graphics.Point? = null
            instrumentation.runOnMainSync {
                val activities = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                val activity = activities.filterIsInstance<OfficialDownloadActivity>().firstOrNull()
                fun findBrowser(v: android.view.View): android.webkit.WebView? {
                    if (v is android.webkit.WebView) return v
                    if (v is android.view.ViewGroup) for (k in 0 until v.childCount) {
                        findBrowser(v.getChildAt(k))?.let { return it }
                    }
                    return null
                }
                val browser = activity?.window?.decorView?.let { findBrowser(it) }
                if (browser == null) latch.countDown()
                else browser.evaluateJavascript("""
                    (() => {
                      for (const e of document.querySelectorAll('a,button,[role=button]')) {
                        if ((e.innerText || '').trim() !== 'Скачать' &&
                            e.getAttribute('aria-label') !== 'Скачать') continue;
                        const r=e.getBoundingClientRect(), x=r.left+r.width/2, y=r.top+r.height/2;
                        if (r.width<1 || r.height<1 || x<0 || y<0 || x>=innerWidth || y>=innerHeight) continue;
                        const hit=document.elementFromPoint(x,y);
                        if (hit && e.contains(hit)) return [x,y,innerWidth];
                      }
                      return [];
                    })()
                """.trimIndent()) { raw ->
                    try {
                        val v = org.json.JSONArray(raw)
                        if (v.length() == 3 && v.getDouble(2)>0) {
                            val loc=IntArray(2)
                            browser.getLocationOnScreen(loc)
                            val scale=browser.width/v.getDouble(2)
                            point=android.graphics.Point(loc[0]+(v.getDouble(0)*scale).toInt(),
                                loc[1]+(v.getDouble(1)*scale).toInt())
                        }
                    } finally { latch.countDown() }
                }
            }
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
            val hit=point
            if (hit != null) {
                device.takeScreenshot(java.io.File(context.filesDir, "download-before-click.png"))
                println("NATIVE_DOWNLOAD_UI hitTestPassed=true")
                device.click(hit.x, hit.y)
                offered=device.wait(Until.hasObject(By.text("Скачать файл").pkg(context.packageName)), 20_000L)
                if (offered) break
            } else {
                // Wait for the normal page UI; never click a hidden underlying control.
                Thread.sleep(1000)
            }
        }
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
