package com.singalarm.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothMotionTest {

    @Test
    fun motionTokensFollowFeatheredRadialRippleTiming() {
        assertTrue(SmoothMotion.RIPPLE_FADE_IN_MS in 100..150)
        assertTrue(SmoothMotion.RIPPLE_EXPAND_MS in 320..420)
        assertTrue(SmoothMotion.RIPPLE_MIN_HOLD_MS in 100L..160L)
        assertTrue(SmoothMotion.RIPPLE_FADE_OUT_MS in 280..380)
        assertTrue(SmoothMotion.STATE_MS in 260..320)

        val quickTapTotalMs = SmoothMotion.RIPPLE_MIN_HOLD_MS + SmoothMotion.RIPPLE_FADE_OUT_MS
        assertTrue(quickTapTotalMs in 420L..500L)

        assertTrue(SmoothMotion.GLOW_ALPHA_NEUTRAL in 0.10f..0.15f)
        assertTrue(SmoothMotion.GLOW_ALPHA_ACCENT in 0.15f..0.22f)
        assertTrue(SmoothMotion.GLOW_ALPHA_ACCENT > SmoothMotion.GLOW_ALPHA_NEUTRAL)
    }

    @Test
    fun smoothGlowIndicationImplementsValueEquality() {
        val a = SmoothGlowIndication(Color(0xFFF2F7F5), SmoothMotion.GLOW_ALPHA_NEUTRAL)
        val b = SmoothGlowIndication(Color(0xFFF2F7F5), SmoothMotion.GLOW_ALPHA_NEUTRAL)
        val c = SmoothGlowIndication(Color(0xFF45E0B5), SmoothMotion.GLOW_ALPHA_ACCENT)

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
    }
}
