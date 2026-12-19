package com.musicflow.app

import org.junit.Assert.*
import org.junit.Test

class MusicFlowTvUpdateChannelTest {
    private fun release(tag: String, asset: String, pre: Boolean = true, draft: Boolean = false,
        url: String = "https://github.com/smoc1983-web/MusicFlow-/releases/download/$tag/$asset") =
        """{"tag_name":"$tag","draft":$draft,"prerelease":$pre,"assets":[{"name":"$asset","size":35700000,"browser_download_url":"$url"}]}"""

    @Test fun tv081ReceivesSignedTv082ChannelOnly() {
        val json = "[" + release("v0.8.2-tv","MusicFlow-TV_0.8.2.apk") + "]"
        assertEquals(802L, MusicFlowUpdates.parseTvReleases(json)?.versionCode)
        assertNull(MusicFlowUpdates.parseOfficialReleases(json))
        assertNull(MusicFlowUpdates.parseTestReleases(json))
    }

    @Test fun tvSelectsOnlyItsLatestReleaseAndPhoneFeedsRemainSeparate() {
        val data = listOf(release("v0.8.0-tv","MusicFlow-TV_0.8.0.apk"),
            release("v0.8.1-tv","MusicFlow-TV_0.8.1.apk"),
            release("v0.8.2-tv","MusicFlow-TV_0.8.2.apk", draft = true),
            release("v0.9.0","MusicFlow_0.9.0.apk", pre = false),
            release("v0.9.1-test","MusicFlow-TEST_0.9.1.apk")).joinToString(",", "[", "]")
        assertEquals(MusicFlowUpdates.UpdateChannel.TV, MusicFlowUpdates.channelForPackage(TvUpdateChannel.PACKAGE))
        assertEquals(801L, MusicFlowUpdates.parseTvReleases(data)?.versionCode)
        assertEquals(900L, MusicFlowUpdates.parseOfficialReleases(data)?.versionCode)
        assertEquals(901L, MusicFlowUpdates.parseTestReleases(data)?.versionCode)
    }

    @Test fun tvRejectsWrongNamesUrlsTagsAndNonPrereleases() {
        val bad = listOf(release("v0.8.1-tv","MusicFlow_0.8.1.apk"),
            release("v0.8.1-tv","MusicFlow-TV_0.8.1.apk", pre = false),
            release("v0.8.1-tv","MusicFlow-TV_0.8.1.apk", url = "https://example.com/file.apk"),
            release("v0.8.100-tv","MusicFlow-TV_0.8.100.apk"),
            release("v0.08.1-tv","MusicFlow-TV_0.08.1.apk"))
        assertNull(MusicFlowUpdates.parseTvReleases(bad.joinToString(",", "[", "]")))
    }

    @Test fun tvAcceptsOnlyThePermanentCertificateOnBothPackages() {
        val stable = setOf(TvUpdateChannel.CERTIFICATE)
        assertTrue(TvUpdateChannel.acceptsSigners(stable, stable))
        assertFalse(TvUpdateChannel.acceptsSigners(setOf("debug"), stable))
        assertFalse(TvUpdateChannel.acceptsSigners(stable, setOf("debug")))
        assertFalse(TvUpdateChannel.acceptsSigners(stable, stable + "other"))
    }
}
