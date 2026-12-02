package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(.5f, BrandTiming.reveal(600f), 0f)
        assertEquals(0f, BrandTiming.scan(1199f), 0f)
        assertEquals(1f, BrandTiming.reveal(1200f), 0f)
        assertEquals(0f, BrandTiming.tip(1200f), 0f)
        assertEquals(.5f, BrandTiming.scan(1290f), 0f)
        assertEquals(1f, BrandTiming.scan(1380f), 0f)
        assertEquals(.86f, BrandTiming.brightness(1380f), .0001f)
        assertEquals(1f, BrandTiming.brightness(1440f), .0001f)
        assertEquals(.78f, BrandTiming.brightness(1620f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor300Milliseconds() {
        assertEquals(0f, BrandTiming.title(1620f), 0f)
        assertTrue(BrandTiming.title(1780f) in .51f.. .99f)
        for (time in 1940..2240) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.78f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertEquals(1f, BrandTiming.entrance(2340f), 0f)
    }
}
