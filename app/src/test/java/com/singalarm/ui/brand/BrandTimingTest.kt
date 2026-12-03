package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(0f, BrandTiming.reveal(0f), 0f)
        assertEquals(1f, BrandTiming.tip(0f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(750f), .0001f)
        assertEquals(0f, BrandTiming.scan(1500f), 0f)
        assertEquals(1f, BrandTiming.reveal(1500f), 0f)
        assertEquals(0f, BrandTiming.tip(1500f), 0f)
        assertEquals(.7f, BrandTiming.scan(1750f), .0001f)
        assertEquals(1f, BrandTiming.scan(2000f), 0f)
        for (time in 0..2000) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(2040f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(2160f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(2260f), 0f)
        assertTrue(BrandTiming.title(2420f) in .51f.. .99f)
        for (time in 2580..3380) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(3381f) > 0f)
        assertEquals(1f, BrandTiming.entrance(3480f), 0f)
    }
}
