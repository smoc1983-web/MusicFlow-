package com.musicflow.app

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.io.IOException

class TorrentMetadataRetryTest {
    @Test fun timeoutRetriesExactlyOnceAndRecovers() = runBlocking {
        var requests = 0
        var notifications = 0
        var pauses = 0
        val result = retryTorrentMetadata(onRetry = { notifications++ }, pause = { pauses++ }) {
            if (++requests == 1) throw SocketTimeoutException("Read timed out")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(2, requests)
        assertEquals(1, notifications)
        assertEquals(1, pauses)
    }

    @Test fun persistentTimeoutStopsAfterTwoAttempts() = runBlocking {
        var requests = 0
        val error = runCatching { retryTorrentMetadata(pause = {}) {
            requests++
            throw SocketTimeoutException("Read timed out")
        } }.exceptionOrNull()
        assertTrue(error is SocketTimeoutException)
        assertEquals(2, requests)
    }

    @Test fun permanentErrorsAndCancellationDoNotRetry() = runBlocking {
        for (error in listOf(TorrentHttpFailure(404), TorrentHttpFailure(403),
            IOException("Перенаправление на посторонний сайт"), CancellationException("cancelled"))) {
            var requests = 0
            val result = runCatching { retryTorrentMetadata(pause = {}) { requests++; throw error } }
            assertSame(error, result.exceptionOrNull())
            assertEquals(1, requests)
        }
    }

    @Test fun temporaryHttpFailureCanRetryButRateLimitIsNotHammered() = runBlocking {
        var requests = 0
        assertEquals("ok", retryTorrentMetadata(pause = {}) {
            if (++requests == 1) throw TorrentHttpFailure(503)
            "ok"
        })
        assertEquals(2, requests)
        assertFalse(torrentTransientFailure(TorrentHttpFailure(429)))
    }
}
