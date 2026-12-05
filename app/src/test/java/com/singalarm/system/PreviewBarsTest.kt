package com.singalarm.system

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewBarsTest {
    @Test fun peakMovesRightContinuouslyAcrossFiveSecondBoundary() {
        val bars = SweepBars(true, false)
        bars.append(124, shortArrayOf(4096), 0, 1)
        val start = 124 * SweepBars.COLUMN_NS
        assertEquals(0f, bars.position(124, start), 0f)
        assertEquals(.004f, bars.position(124, start + 20_000_000), .00001f)
        assertEquals(.5f, bars.position(124, start + 2_500_000_000), .00001f)
        assertEquals(1f, bars.position(124, start + 5_000_000_000), .00001f)
    }

    @Test fun microphoneStartsAtSharedTimeAndSplitsAcrossColumns() {
        val bars = SweepBars(false, true)
        bars.microphone(ShortArray(640) { if (it < 320) 4096 else 32767 }, 2_500_000_000L, 16000)
        val now = 63 * SweepBars.COLUMN_NS
        assertEquals(-1f, bars.position(61, now), 0f)
        assertEquals(.008f, bars.position(62, now), .00001f)
        assertEquals(0f, bars.position(63, now), 0f)
        assertEquals(13.78858f, bars.halfHeight(62, 100f, 2f), .001f)
        assertEquals(38.9994f, bars.halfHeight(63, 100f, 2f), .001f)
    }

    @Test fun shortFinalWindowUsesAvailableSamples() {
        val bars = PreviewBars(true)
        bars.reference(ShortArray(321) { 4096 },320)
        assertEquals(.5f,bars.levelAt(0),.0001f)
    }
    @Test fun loopRetainsTailAndAdvancesMissingSamplesAsSilence() {
        val bars = PreviewBars(true)
        val pcm = ShortArray(640) { if (it < 320) 2048 else 4096 }
        repeat(144) { bars.reference(pcm,320) }
        bars.reference(pcm,0)
        assertEquals(.25f,bars.levelAt(0),.0001f)
        assertEquals(.5f,bars.levelAt(1),.0001f)
        bars.reference(null,0)
        assertEquals(0f,bars.levelAt(0),0f)
        assertEquals(.25f,bars.levelAt(1),.0001f)
    }

    @Test fun microphoneAccumulatesPartialReadsIntoFortyMillisecondBars() {
        val bars = PreviewBars(false,true)
        bars.recording(ShortArray(400) { 4096 })
        assertEquals(0f,bars.levelAt(0),0f)
        bars.recording(ShortArray(240) { 4096 })
        bars.recording(ShortArray(640))
        assertEquals(0f,bars.levelAt(0),0f)
        assertEquals(.5f,bars.levelAt(1),.0001f)
    }
}
