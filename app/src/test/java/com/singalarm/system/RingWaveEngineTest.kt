package com.singalarm.system

import com.singalarm.audio.MelodyTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class RingWaveEngineTest {

    @Test
    fun leadTrailAlignsWithCurrentPitchAfterOneSecond() {
        val engine = RingWaveEngine()
        // 4 seconds of 8kHz audio (100 pitch frames @ 40ms each) with smooth rising/falling melody
        val frames = 100
        val pcm = ShortArray(frames * MelodyTemplate.FRAME) { i ->
            (sin(2.0 * PI * 220.0 * i / MelodyTemplate.RATE) * 12000).toInt().toShort()
        }
        val pitches = FloatArray(frames) { idx ->
            val phase = idx / 25.0 * PI
            (220.0 * Math.pow(2.0, 0.45 * sin(phase))).toFloat()
        }
        val template = MelodyTemplate(pcm, pitches)

        var timeMs = 0L
        repeat(180) { // 3.0s @ 60Hz
            engine.feedMusic(timeMs, template, playing = true)
            engine.step(1f / 60f)
            timeMs += 16L
        }

        assertTrue("origTrail should have > LEAD_STEPS samples", engine.origTrailSize > RingWaveEngine.LEAD_STEPS)
        val purpleAtSingHead = engine.origTrailAt(engine.origTrailSize - 1 - RingWaveEngine.LEAD_STEPS)
        assertEquals(
            "1.0s-ahead trail passing singHead should match current original pitch",
            engine.pitchNow,
            purpleAtSingHead,
            0.08f
        )
    }

    @Test
    fun barsMoveWithoutStuckColumnsAndNeverFlatTopUnderMaxLoudness() {
        val engine = RingWaveEngine()
        val bands = FloatArray(RingWaveEngine.BANDS)
        val minSeen = FloatArray(RingWaveEngine.BARS) { Float.MAX_VALUE }
        val maxSeen = FloatArray(RingWaveEngine.BARS) { 0f }

        // Test 1: brick-walled maximum loudness across all bands
        bands.fill(1.0f)
        repeat(300) { frame ->
            engine.feedTestBands(bands, pitchNowNorm = 0.8f, pitchLeadNorm = 0.8f, beat = (frame % 36 == 0))
            engine.step(1f / 60f)
            if (frame > 60) {
                for (i in 0 until RingWaveEngine.BARS) {
                    val h = engine.barHeights[i]
                    if (h < minSeen[i]) minSeen[i] = h
                    if (h > maxSeen[i]) maxSeen[i] = h
                }
            }
        }

        val snapshot = engine.barHeights.copyOf()
        val minSnap = snapshot.min()
        val maxSnap = snapshot.max()
        assertTrue("Max loudness should preserve height variation (no flat plateau), got $minSnap..$maxSnap", maxSnap - minSnap > 0.20f)
        val stuckBars = (0 until RingWaveEngine.BARS).count { maxSeen[it] - minSeen[it] < 0.08f }
        assertEquals("No bar should remain frozen/stuck", 0, stuckBars)
    }

    @Test
    fun trailsStayStrictlyClampedWithinBoundsUnderExtremePitchAndDeviation() {
        val engine = RingWaveEngine()
        val bands = FloatArray(RingWaveEngine.BANDS) { 0.9f }
        repeat(120) {
            engine.feedTestBands(bands, pitchNowNorm = 1.0f, pitchLeadNorm = 1.0f, beat = false)
            engine.feedTestVoice(dev = 1.0f, vol = 1.0f, matched = false)
            engine.step(1f / 60f)
        }
        for (i in 0 until engine.origTrailSize) {
            assertTrue(abs(engine.origTrailAt(i)) <= 1f)
        }
        for (i in 0 until engine.userTrailSize) {
            assertTrue(abs(engine.userTrailPitchAt(i)) <= 1f)
        }
    }

    @Test
    fun fallbackWithoutTemplateProducesSmoothNonZeroMotion() {
        val engine = RingWaveEngine()
        repeat(90) {
            engine.feedMusic(positionMs = null, template = null, playing = true)
            engine.step(1f / 60f)
        }
        assertTrue(engine.origTrailSize > 30)
        assertTrue(engine.barHeights.any { it > 0.1f })
    }

    @Test
    fun feedVoiceDetectsPitchAndDecaysAfterSilenceTimeout() {
        val engine = RingWaveEngine()
        val rate = 16000
        // 16kHz 220Hz sine wave (~60ms block) with DC offset to verify DC removal
        val voiced = ShortArray(960) { i ->
            (1200 + sin(2.0 * PI * 220.0 * i / rate) * 14000).toInt().toShort()
        }
        val estimated = RingWaveEngine.estimatePitchHz(voiced, rate)
        assertEquals("Should estimate ~220Hz accurately despite DC offset", 220f, estimated, 12f)

        repeat(20) {
            engine.feedVoice(voiced, rate, matched = true)
            engine.step(1f / 60f)
        }
        assertTrue("Voiced input should raise userVol", engine.userVol > 0.5f)
        assertTrue("Matched hint should raise userMatch", engine.userMatch > 0.6f)

        // Advance > 400ms without voice blocks -> should smoothly decay to silence
        repeat(45) {
            engine.step(1f / 60f)
        }
        assertTrue("Silence timeout should decay userVol near 0, got ${engine.userVol}", engine.userVol < 0.15f)
    }
}
