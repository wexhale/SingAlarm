package com.singalarm.system

import org.junit.Assert.*
import org.junit.Test

class SingingCaptureTest {
    @Test fun zeroProgressAndRepeatedStartKeepOriginalAttempt() {
        val capture = SingingCapture<Any> {}
        val first = Any()
        capture.begin(first) {}
        assertTrue(capture.started)
        assertFalse(capture.active)
        capture.begin(Any()) { fail("duplicate promotion") }
        capture.onAudio(first, false, {}, { fail("premature finish") })
        assertTrue(capture.active)
    }

    @Test fun failedPromotionAllowsRetry() {
        val capture = SingingCapture<Any> {}
        assertThrows(SecurityException::class.java) {
            capture.begin(Any()) { throw SecurityException() }
        }
        assertFalse(capture.started)
        capture.begin(Any()) {}
        assertTrue(capture.started)
    }

    @Test fun backgroundCompletionReleasesOnceAndNextRingIgnoresLateAudio() {
        val released = mutableListOf<Any>()
        val capture = SingingCapture<Any> { released.add(it) }
        val first = Any()
        capture.begin(first) {}
        var published = false
        capture.onAudio(first, true, { published = true }, capture::stop)
        assertTrue(published)
        capture.stop()
        assertEquals(listOf(first), released)
        assertFalse(capture.started)
        capture.begin(Any()) {}
        capture.onAudio(first, true, { fail("stale progress") }, { fail("stale finish") })
        assertFalse(capture.active)
        assertTrue(capture.started)
    }
}
