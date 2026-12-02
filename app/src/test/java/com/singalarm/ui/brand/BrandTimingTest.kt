package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTimingTest {
    @Test fun scanStartsAfterDrawingAndPrecedesPulse() {
        assertEquals(.7f, BrandTiming.reveal(500f), .0001f)
        assertEquals(0f, BrandTiming.scan(1000f), 0f)
        assertEquals(1f, BrandTiming.reveal(1000f), 0f)
        assertEquals(0f, BrandTiming.tip(1000f), 0f)
        assertEquals(.7f, BrandTiming.scan(1240f), .0001f)
        assertEquals(1f, BrandTiming.scan(1480f), 0f)
        for (time in 0..1480) {
            assertEquals(.34f, BrandTiming.brightness(time.toFloat()), .0001f)
        }
        assertEquals(1f, BrandTiming.brightness(1520f), .0001f)
        assertEquals(.83f, BrandTiming.brightness(1640f), .0001f)
    }

    @Test fun titleEasesOutThenHoldsFor500Milliseconds() {
        assertEquals(0f, BrandTiming.title(1740f), 0f)
        assertTrue(BrandTiming.title(1900f) in .51f.. .99f)
        for (time in 2060..2560) {
            assertEquals(1f, BrandTiming.title(time.toFloat()), 0f)
            assertEquals(.83f, BrandTiming.brightness(time.toFloat()), .0001f)
            assertEquals(0f, BrandTiming.entrance(time.toFloat()), 0f)
        }
        assertTrue(BrandTiming.entrance(2561f) > 0f)
        assertEquals(1f, BrandTiming.entrance(2660f), 0f)
    }
}
