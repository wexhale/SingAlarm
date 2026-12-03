package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(0f, BrandTiming.reveal(1100f), 0f)
        assertEquals(1f, BrandTiming.tip(1100f), 0f)
        assertEquals(.5625f, BrandTiming.reveal(1800f), .0001f)
        assertEquals(0f, BrandTiming.scan(2500f), 0f)
        assertEquals(1f, BrandTiming.reveal(2500f), 0f)
        assertEquals(0f, BrandTiming.tip(2500f), 0f)
        assertEquals(.7f, BrandTiming.scan(2740f), .0001f)
        assertEquals(1f, BrandTiming.scan(2980f), 0f)
        for (time in 0..2980) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(3020f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(3140f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor800Milliseconds() {
        assertEquals(0f, BrandTiming.title(3240f), 0f)
        assertTrue(BrandTiming.title(3400f) in .51f.. .99f)
        for (time in 3560..4360) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(4361f) > 0f)
        assertEquals(1f, BrandTiming.entrance(4460f), 0f)
    }
}
