package com.musicflow.app

import okhttp3.Headers
import org.junit.Assert.*
import org.junit.Test

class MusicCacheReasonTest {
    private val url = "https://example.org/track.mp3"
    private val good = Headers.headersOf("Cache-Control", "public, max-age=3600",
        "Content-Type", "audio/mpeg", "Content-Length", "1024")

    @Test fun absentPermissionIsDistinctFromExplicitProhibition() {
        assertEquals(MusicCacheReason.MISSING_PUBLIC, MusicHttpCachePolicy.reason(
            url, emptySet(), 200, good.newBuilder().removeAll("Cache-Control").build()))
        assertEquals(MusicCacheReason.NO_STORE, MusicHttpCachePolicy.reason(
            url, emptySet(), 200, good.newBuilder().set("Cache-Control", "no-store").build()))
        assertEquals(MusicCacheReason.MISSING_MAX_AGE, MusicHttpCachePolicy.reason(
            url, emptySet(), 200, good.newBuilder().set("Cache-Control", "public").build()))
    }

    @Test fun publicFiniteAudioIsAllowedAndPolicyAgrees() {
        assertEquals(MusicCacheReason.ALLOWED, MusicHttpCachePolicy.reason(url, emptySet(), 200, good))
        assertTrue(MusicHttpCachePolicy.mayStore(url, emptySet(), 200, good))
        assertEquals(MusicCacheReason.PARTIAL_RESPONSE, MusicHttpCachePolicy.reason(url, emptySet(), 206, good))
        assertFalse(MusicHttpCachePolicy.mayStore(url, emptySet(), 206, good))
    }

    @Test fun privateSessionAndTemporaryUrlRemainExcluded() {
        assertEquals(MusicCacheReason.URL_OR_REQUEST, MusicHttpCachePolicy.reason(
            "$url?token=redacted", emptySet(), 200, good))
        assertEquals(MusicCacheReason.SESSION_COOKIE, MusicHttpCachePolicy.reason(
            url, emptySet(), 200, good.newBuilder().set("Set-Cookie", "session=test").build()))
        assertEquals(MusicCacheReason.PRIVATE, MusicHttpCachePolicy.reason(
            url, emptySet(), 200, good.newBuilder().set("Cache-Control", "private, max-age=3600").build()))
    }
}
