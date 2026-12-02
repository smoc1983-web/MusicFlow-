package com.musicflow.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CinemaWatchedPersistenceAndroidTest {
    @Test fun marksPersistAndResetIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "test-watched:" + UUID.randomUUID().toString()
        val first = "$prefix:episode1"
        val second = "$prefix:episode2"
        try {
            CinemaLabSources.setWatched(context, first, true)
            assertTrue(first in CinemaLabSources.watchedKeys(context))
            assertFalse(second in CinemaLabSources.watchedKeys(context))
            CinemaLabSources.setWatched(context, second, true)
            CinemaLabSources.setWatched(context, first, false)
            assertFalse(first in CinemaLabSources.watchedKeys(context))
            assertTrue(second in CinemaLabSources.watchedKeys(context))
        } finally {
            CinemaLabSources.setWatched(context, first, false)
            CinemaLabSources.setWatched(context, second, false)
        }
    }
}
