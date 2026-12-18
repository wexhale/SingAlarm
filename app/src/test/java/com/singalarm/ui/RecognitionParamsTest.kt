package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionParamsTest {
    @Test
    fun `pitch mode labels match all five continuous intervals`() {
        assertEquals("仅看音量 · 不限音调", RecognitionParamsMath.pitchModeLabel(0))
        assertEquals("宽松 · 允许八度", RecognitionParamsMath.pitchModeLabel(1))
        assertEquals("宽松 · 允许八度", RecognitionParamsMath.pitchModeLabel(30))
        assertEquals("标准 · 允许八度", RecognitionParamsMath.pitchModeLabel(31))
        assertEquals("标准 · 允许八度", RecognitionParamsMath.pitchModeLabel(60))
        assertEquals("严格 · 需原八度", RecognitionParamsMath.pitchModeLabel(61))
        assertEquals("严格 · 需原八度", RecognitionParamsMath.pitchModeLabel(99))
        assertEquals("挑战 · 原曲音高", RecognitionParamsMath.pitchModeLabel(100))
    }

    @Test
    fun `pitch tolerance band narrows monotonically from 1 to 100`() {
        var prev = RecognitionParamsMath.pitchBandHalfDp(1)
        for (p in 2..100) {
            val curr = RecognitionParamsMath.pitchBandHalfDp(p)
            assertTrue("Expected band at $p ($curr) < band at ${p - 1} ($prev)", curr < prev)
            prev = curr
        }
        assertTrue(RecognitionParamsMath.pitchBandHalfDp(100) in 2.5f..4.5f)
    }

    @Test
    fun `octave allowance alpha fades smoothly after 48 and disappears by 64`() {
        assertEquals(0f, RecognitionParamsMath.pitchOctaveAlpha(0), 1e-4f)
        assertEquals(1f, RecognitionParamsMath.pitchOctaveAlpha(1), 1e-4f)
        assertEquals(1f, RecognitionParamsMath.pitchOctaveAlpha(35), 1e-4f)
        assertEquals(1f, RecognitionParamsMath.pitchOctaveAlpha(48), 1e-4f)
        assertTrue(RecognitionParamsMath.pitchOctaveAlpha(56) in 0.4f..0.6f)
        assertEquals(0f, RecognitionParamsMath.pitchOctaveAlpha(64), 1e-4f)
        assertEquals(0f, RecognitionParamsMath.pitchOctaveAlpha(100), 1e-4f)
    }

    @Test
    fun `duration snaps gently around 10 30 60 and clamps to 5 to 60`() {
        assertEquals(5, RecognitionParamsMath.snapDurationSeconds(2f))
        assertEquals(10, RecognitionParamsMath.snapDurationSeconds(10.8f))
        assertEquals(14, RecognitionParamsMath.snapDurationSeconds(14.1f))
        assertEquals(30, RecognitionParamsMath.snapDurationSeconds(29.3f))
        assertEquals(60, RecognitionParamsMath.snapDurationSeconds(59.4f))
        assertEquals(60, RecognitionParamsMath.snapDurationSeconds(75f))
    }

    @Test
    fun `volume label shows 最低 at zero and percentage otherwise`() {
        assertEquals("最低", RecognitionParamsMath.formatVolumeLabel(0))
        assertEquals("19%", RecognitionParamsMath.formatVolumeLabel(19))
        assertEquals("100%", RecognitionParamsMath.formatVolumeLabel(100))
    }
}
