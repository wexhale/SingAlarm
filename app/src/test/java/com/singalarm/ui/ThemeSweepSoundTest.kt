package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThemeSweepSoundTest {

    @Test fun cyberSweepSynthesizesNonSilentStereoPcmForBothDirections() {
        val sampleRate = 44100
        val expectedSamples = (sampleRate.toLong() * THEME_SWEEP_DURATION_MS / 1000L).toInt() * 2
        for (reverse in listOf(false, true)) {
            val pcm = synthesizeThemeSweepPcm(
                reverse = reverse,
                durationMs = THEME_SWEEP_DURATION_MS,
                sampleRate = sampleRate
            )
            assertEquals("Stereo sample count mismatch for reverse=$reverse", expectedSamples, pcm.size)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("Expected audible peak for reverse=$reverse, got $peak", peak > 8000)
            // Ends cleanly near silence (no click at tail)
            val tailPeak = pcm.takeLast(64).maxOf { abs(it.toInt()) }
            assertTrue("Expected clean fade-out tail for reverse=$reverse, got $tailPeak", tailPeak < 600)
        }
    }
}
