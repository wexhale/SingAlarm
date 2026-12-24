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

    @Test
    fun `recognition sound feedback curves are monotonic and within SoundPool bounds`() {
        assertEquals(0.15f, recognitionVolumeGain(0), 1e-4f)
        assertEquals(0.90f, recognitionVolumeGain(100), 1e-4f)
        var prevGain = recognitionVolumeGain(0)
        var prevPitchRate = recognitionPitchRate(0)
        for (p in 1..100) {
            val g = recognitionVolumeGain(p)
            val r = recognitionPitchRate(p)
            assertTrue("Expected volume gain at $p ($g) > $prevGain", g > prevGain)
            assertTrue("Expected pitch rate at $p ($r) > $prevPitchRate", r > prevPitchRate)
            assertTrue("Pitch rate $r out of SoundPool range", r in 0.5f..2.0f)
            prevGain = g
            prevPitchRate = r
        }
        assertEquals(0.75f, recognitionPitchRate(0), 1e-4f)
        assertEquals(1.50f, recognitionPitchRate(100), 1e-4f)

        var prevDurRate = recognitionDurationRate(5)
        for (s in 6..60) {
            val r = recognitionDurationRate(s)
            assertTrue("Expected duration rate at $s ($r) > $prevDurRate", r > prevDurRate)
            assertTrue("Duration rate $r out of SoundPool range", r in 0.5f..2.0f)
            prevDurRate = r
        }
    }

    @Test
    fun `pitch mode bucket partitions all five continuous intervals`() {
        assertEquals(0, pitchModeBucket(0))
        assertEquals(1, pitchModeBucket(1))
        assertEquals(1, pitchModeBucket(30))
        assertEquals(2, pitchModeBucket(31))
        assertEquals(2, pitchModeBucket(60))
        assertEquals(3, pitchModeBucket(61))
        assertEquals(3, pitchModeBucket(99))
        assertEquals(4, pitchModeBucket(100))
    }

    @Test
    fun `synthesized recognition sounds are non-silent decaying transients`() {
        val rate = 44100
        val sounds = listOf(
            "durationTick" to synthesizeDurationTickPcm(rate),
            "durationSnap" to synthesizeDurationSnapPcm(rate),
            "volumePulse" to synthesizeVolumePulsePcm(rate),
            "pitchTone" to synthesizePitchTonePcm(rate),
            "pitchMilestone" to synthesizePitchMilestonePcm(rate)
        )
        fun energy(segment: List<Short>) = segment.sumOf { it.toDouble() * it }
        for ((name, samples) in sounds) {
            assertTrue("$name should be non-empty", samples.size >= rate / 60)
            val peak = samples.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("$name peak ($peak) should be audible", peak > 3000)
            assertTrue(
                "$name should decay toward the tail",
                energy(samples.take(samples.size / 2)) > energy(samples.takeLast(samples.size / 4))
            )
            val wav = buildMonoPcm16Wav(samples, rate)
            assertEquals(44 + samples.size * 2, wav.size)
        }
    }
}
