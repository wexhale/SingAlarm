package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    private val timing = BrandTiming(LaunchStyle.Ring)

    @Test fun linearStylesKeepTheirClockAndWaveSequence() {
        val together = BrandTiming(LaunchStyle.Together)
        assertEquals(1f, together.reveal(1500f), 0f)
        assertEquals(0f, together.scan(1500f), 0f)
        assertEquals(.7f, together.scan(1640f), .0001f)
        assertEquals(1f, together.scan(1780f), 0f)
        assertEquals(1f, together.clockFade(1780f), 0f)
        val sequential = BrandTiming(LaunchStyle.Sequential)
        assertEquals(0f, sequential.reveal(1100f), 0f)
        assertEquals(.5f, sequential.clockFade(1100f), 0f)
        assertEquals(0f, sequential.clockFade(1200f), 0f)
        assertEquals(0f, sequential.scan(2700f), 0f)
        assertEquals(.7f, sequential.scan(2840f), .0001f)
        assertEquals(1f, sequential.scan(2980f), 0f)
    }
    @Test fun ringClosesBeforePulse() {
        assertEquals(0f, timing.reveal(0f), 0f)
        assertEquals(1f, timing.tip(0f), 0f)
        assertEquals(.5625f, timing.reveal(1000f), .0001f)
        assertEquals(1f, timing.reveal(2000f), 0f)
        assertEquals(0f, timing.tip(2000f), 0f)
        assertEquals(1f, timing.pulse(2060f), 0f)
        assertEquals(1f, timing.pulse(2140f), 0f)
        assertEquals(0f, timing.pulse(2320f), 0f)
        for (time in 0..2000) {
            assertEquals(.34f, timing.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, timing.brightness(2060f), .0001f)
        assertEquals(.83f, timing.brightness(2320f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor1200Milliseconds() {
        assertEquals(0f, timing.title(2320f), 0f)
        assertTrue(timing.title(2480f) in .51f.. .99f)
        assertEquals(0f, timing.shine(2640f), 0f)
        assertEquals(.5f, timing.shine(2865f), 0f)
        assertEquals(1f, timing.shine(3090f), 0f)
        for (time in 3090..4290) {
            assertEquals(1f, timing.title(time.toFloat()), 0f)
            assertEquals(.83f, timing.brightness(time.toFloat()), .0001f)
            assertEquals(0f, timing.entrance(time.toFloat()), 0f)
        }
        assertTrue(timing.entrance(4291f) > 0f)
        assertEquals(4390, timing.duration)
        assertEquals(1f, timing.entrance(4390f), 0f)
    }
}
