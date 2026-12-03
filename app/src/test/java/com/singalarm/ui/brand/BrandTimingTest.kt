package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun ringClosesBeforePulse() {
        assertEquals(0f, BrandTiming.reveal(0f), 0f)
        assertEquals(1f, BrandTiming.tip(0f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(1500f), .0001f)
        assertEquals(1f, BrandTiming.reveal(3000f), 0f)
        assertEquals(0f, BrandTiming.tip(3000f), 0f)
        assertEquals(1f, BrandTiming.pulse(3060f), 0f)
        assertEquals(1f, BrandTiming.pulse(3140f), 0f)
        assertEquals(0f, BrandTiming.pulse(3320f), 0f)
        for (time in 0..3000) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(3060f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(3320f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(3320f), 0f)
        assertTrue(BrandTiming.title(3480f) in .51f.. .99f)
        assertEquals(0f, BrandTiming.shine(3640f), 0f)
        assertEquals(.5f, BrandTiming.shine(3865f), 0f)
        assertEquals(1f, BrandTiming.shine(4090f), 0f)
        for (time in 4090..4890) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(4891f) > 0f)
        assertEquals(1f, BrandTiming.entrance(4990f), 0f)
    }
}
