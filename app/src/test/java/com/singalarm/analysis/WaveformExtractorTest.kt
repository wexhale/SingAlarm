package com.singalarm.analysis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WaveformExtractorTest {
    @Test fun silenceHasVisibleFloor() {
        assertArrayEquals(FloatArray(72) { 0.08f }, WaveformExtractor.normalize(FloatArray(72)), 0f)
    }

    @Test fun percentileIgnoresIsolatedPeakAndCompressesQuietWindows() {
        val values = FloatArray(72) { 0.4f }
        values[0] = 0.1f
        values[71] = 1f
        val bars = WaveformExtractor.normalize(values)
        assertEquals(0.5f, bars.first(), 0.0001f)
        assertEquals(1f, bars[36], 0f)
        assertEquals(1f, bars.last(), 0f)
    }
}
