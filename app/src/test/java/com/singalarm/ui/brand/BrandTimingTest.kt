package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(0f, BrandTiming.reveal(160f), 0f)
        assertEquals(1f, BrandTiming.tip(160f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(760f), .0001f)
        assertEquals(0f, BrandTiming.scan(1360f), 0f)
        assertEquals(1f, BrandTiming.reveal(1360f), 0f)
        assertEquals(0f, BrandTiming.tip(1360f), 0f)
        assertEquals(.7f, BrandTiming.scan(1600f), .0001f)
        assertEquals(1f, BrandTiming.scan(1840f), 0f)
        for (time in 0..1840) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(1880f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(2000f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(2100f), 0f)
        assertTrue(BrandTiming.title(2260f) in .51f.. .99f)
        for (time in 2420..3220) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(3221f) > 0f)
        assertEquals(1f, BrandTiming.entrance(3320f), 0f)
    }
}
