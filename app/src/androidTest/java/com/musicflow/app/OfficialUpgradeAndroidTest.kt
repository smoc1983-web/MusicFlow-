package com.musicflow.app

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Two invocations on the same lab device, separated by adb install -r. */
class OfficialUpgradeAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val history = SearchHistoryStore(context, SearchSection.MUSIC)

    @Test fun beforeUpgrade() {
        assertEquals(args.getString("expectedPackage") ?: "com.musicflow.preview", context.packageName)
        history.record(requireNotNull(args.getString("marker")))
        assertTrue(context.getSharedPreferences("search_history", 0).edit().commit())
    }

    @Test fun afterUpgrade() {
        val marker = requireNotNull(args.getString("marker"))
        assertEquals(marker, history.read().first())
        history.remove(marker)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        assertEquals(args.getString("version"), version)
        val latest = runBlocking { MusicFlowUpdates.latestRelease(context) }
        assertEquals("v" + args.getString("previous"), latest?.version)
        if (context.packageName == TvUpdateChannel.PACKAGE) {
            val tag = "v$version"
            val name = requireNotNull(TvUpdateChannel.assetName(tag))
            val url = "https://github.com/smoc1983-web/MusicFlow-/releases/download/$tag/$name"
            val feed = """[{"tag_name":"$tag","draft":false,"prerelease":true,
                "assets":[{"name":"$name","size":${args.getString("bytes")},"browser_download_url":"$url"}]}]"""
            assertEquals(tag, MusicFlowUpdates.parseTvReleases(feed)?.version)
            return
        }
        val url = "https://github.com/smoc1983-web/MusicFlow-/releases/download/v$version/MusicFlow_$version.apk"
        val feed = """[{"tag_name":"v$version","draft":false,"prerelease":false,
          "assets":[{"name":"MusicFlow_$version.apk","size":${args.getString("bytes")},"browser_download_url":"$url"}]}]"""
        assertEquals("v$version", MusicFlowUpdates.parseOfficialReleases(feed)?.version)
    }
}
