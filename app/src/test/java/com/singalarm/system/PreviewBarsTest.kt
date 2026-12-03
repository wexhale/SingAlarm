package com.singalarm.system

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewBarsTest {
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
