package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeAuditionTest {
    @Test fun previewsTheBoundaryThatMoved() {
        assertEquals(12_000L, rangeAuditionStart(12_000, 28_000, true))
        assertEquals(25_000L, rangeAuditionStart(12_000, 28_000, false))
        assertEquals(0L, rangeAuditionStart(0, 2_000, false))
    }
}
