package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(.7f, BrandTiming.reveal(380f), .0001f)
        assertEquals(0f, BrandTiming.scan(760f), 0f)
        assertEquals(1f, BrandTiming.reveal(760f), 0f)
        assertEquals(0f, BrandTiming.tip(760f), 0f)
        assertEquals(.7f, BrandTiming.scan(1000f), .0001f)
        assertEquals(1f, BrandTiming.scan(1240f), 0f)
        assertEquals(.64f, BrandTiming.brightness(1240f), .0001f)
        assertEquals(1f, BrandTiming.brightness(1280f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(1400f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor300Milliseconds() {
        assertEquals(0f, BrandTiming.title(1500f), 0f)
        assertTrue(BrandTiming.title(1660f) in .51f.. .99f)
        for (time in 1820..2120) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertEquals(1f, BrandTiming.entrance(2220f), 0f)
    }
}
