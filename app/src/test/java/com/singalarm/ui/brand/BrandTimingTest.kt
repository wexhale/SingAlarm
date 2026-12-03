package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    private val timing = BrandTiming(LaunchStyle.Ring)

    @Test fun linearStylesKeepTheirClockAndWaveSequence() {
        val together = BrandTiming(LaunchStyle.Together)
        assertEquals(1f, together.reveal(1500f), 0f)
        assertEquals(1f, together.scan(2000f), 0f)
        assertEquals(1f, together.clockFade(2000f), 0f)
        val sequential = BrandTiming(LaunchStyle.Sequential)
        assertEquals(0f, sequential.reveal(1100f), 0f)
        assertEquals(.5f, sequential.clockFade(1100f), 0f)
        assertEquals(0f, sequential.clockFade(1200f), 0f)
        assertEquals(1f, sequential.scan(3180f), 0f)
    }
    @Test fun ringClosesBeforePulse() {
        assertEquals(0f, timing.reveal(0f), 0f)
        assertEquals(1f, timing.tip(0f), 0f)
        assertEquals(.5625f, timing.reveal(1500f), .0001f)
        assertEquals(1f, timing.reveal(3000f), 0f)
        assertEquals(0f, timing.tip(3000f), 0f)
        assertEquals(1f, timing.pulse(3060f), 0f)
        assertEquals(1f, timing.pulse(3140f), 0f)
        assertEquals(0f, timing.pulse(3320f), 0f)
        for (time in 0..3000) {
            assertEquals(.34f, timing.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, timing.brightness(3060f), .0001f)
        assertEquals(.83f, timing.brightness(3320f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, timing.title(3320f), 0f)
        assertTrue(timing.title(3480f) in .51f.. .99f)
        assertEquals(0f, timing.shine(3640f), 0f)
        assertEquals(.5f, timing.shine(3865f), 0f)
        assertEquals(1f, timing.shine(4090f), 0f)
        for (time in 4090..4890) {
            assertEquals(1f, timing.title(time.toFloat()), 0f)
            assertEquals(.83f, timing.brightness(time.toFloat()), .0001f)
            assertEquals(0f, timing.entrance(time.toFloat()), 0f)
        }
        assertTrue(timing.entrance(4891f) > 0f)
        assertEquals(1f, timing.entrance(4990f), 0f)
    }
}
