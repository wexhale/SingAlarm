package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(0f, BrandTiming.reveal(1200f), 0f)
        assertEquals(1f, BrandTiming.tip(1200f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(2000f), .0001f)
        assertEquals(0f, BrandTiming.scan(2800f), 0f)
        assertEquals(1f, BrandTiming.reveal(2800f), 0f)
        assertEquals(0f, BrandTiming.tip(2800f), 0f)
        assertEquals(.7f, BrandTiming.scan(3040f), .0001f)
        assertEquals(1f, BrandTiming.scan(3280f), 0f)
        for (time in 0..3280) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(3320f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(3440f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(3540f), 0f)
        assertTrue(BrandTiming.title(3700f) in .51f.. .99f)
        for (time in 3860..4660) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(4661f) > 0f)
        assertEquals(1f, BrandTiming.entrance(4760f), 0f)
    }
}
