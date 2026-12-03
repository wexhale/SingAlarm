package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(0f, BrandTiming.reveal(1100f), 0f)
        assertEquals(1f, BrandTiming.tip(1100f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(1900f), .0001f)
        assertEquals(0f, BrandTiming.scan(2700f), 0f)
        assertEquals(1f, BrandTiming.reveal(2700f), 0f)
        assertEquals(0f, BrandTiming.tip(2700f), 0f)
        assertEquals(.7f, BrandTiming.scan(2940f), .0001f)
        assertEquals(1f, BrandTiming.scan(3180f), 0f)
        for (time in 0..3180) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(3220f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(3340f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(3440f), 0f)
        assertTrue(BrandTiming.title(3600f) in .51f.. .99f)
        for (time in 3760..4560) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(4561f) > 0f)
        assertEquals(1f, BrandTiming.entrance(4660f), 0f)
    }
}
