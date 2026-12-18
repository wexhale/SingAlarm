package com.singalarm.ui

import org.junit.Assert.*
import org.junit.Test

class ClockHandPickerTest {
    @Test fun hourAngleFollowsMinuteOffsetWhenIdleAndSnapsWhenAligned() {
        assertEquals(225f, hourTargetAngleDeg(7, 30, alignedToInteger = false), 0.01f)
        assertEquals(210f, hourTargetAngleDeg(7, 30, alignedToInteger = true), 0.01f)
        assertEquals(0f, hourTargetAngleDeg(0, 0, alignedToInteger = false), 0.01f)
        assertEquals(0f, hourTargetAngleDeg(12, 0, alignedToInteger = true), 0.01f)
    }

    @Test fun angleTo24HourHandlesMidnightNoonAndAmPm() {
        assertEquals(0, angleToHour24(0f, isPm = false))
        assertEquals(12, angleToHour24(0f, isPm = true))
        assertEquals(0, angleToHour24(355f, isPm = false))
        assertEquals(19, angleToHour24(210f, isPm = true))
        assertEquals(7, angleToHour24(210f, isPm = false))
    }

    @Test fun toggleAmPmPreserves12HourFaceAndMapsMidnightNoon() {
        assertEquals(12, toggleAmPmHour(0, toPm = true))
        assertEquals(0, toggleAmPmHour(12, toPm = false))
        assertEquals(19, toggleAmPmHour(7, toPm = true))
        assertEquals(7, toggleAmPmHour(19, toPm = false))
    }

    @Test fun minuteAngleWrapsCleanlyAcrossTwelveOClock() {
        assertEquals(0, angleToMinute(359f))
        assertEquals(0, angleToMinute(2f))
        assertEquals(59, angleToMinute(354f))
        assertEquals(23, angleToMinute(138f))
    }

    @Test fun shortestAngleAndLerpCrossZeroWithoutReversing() {
        assertEquals(4f, shortestAngleDiffDeg(358f, 2f), 0.01f)
        val mid = lerpAngleDeg(358f, 2f, 0.5f)
        assertEquals(0f, mid, 0.01f)
    }

    @Test fun hitTestPrefersMinuteHandOnOverlapAndIgnoresFarTouches() {
        // 06:30 重合（两根针都指向下方 180°）
        val overlapHit = hitTestClockHand(
            px = 150f, py = 200f,
            cx = 150f, cy = 150f,
            hourDeg = 180f, minuteDeg = 180f,
            hourLen = 68f, minuteLen = 102f,
            threshold = 38f, overlapBias = 10f
        )
        assertEquals(ClockHand.MINUTE, overlapHit)

        // 03:00 明确命中时针（右方 90°）
        val hourHit = hitTestClockHand(
            px = 210f, py = 150f,
            cx = 150f, cy = 150f,
            hourDeg = 90f, minuteDeg = 0f,
            hourLen = 68f, minuteLen = 102f,
            threshold = 38f, overlapBias = 10f
        )
        assertEquals(ClockHand.HOUR, hourHit)

        // 远离两根指针的左下角空白不命中
        val miss = hitTestClockHand(
            px = 40f, py = 260f,
            cx = 150f, cy = 150f,
            hourDeg = 90f, minuteDeg = 0f,
            hourLen = 68f, minuteLen = 102f,
            threshold = 38f, overlapBias = 10f
        )
        assertNull(miss)
    }

    @Test fun dualThemesProduceDistinctPalettes() {
        val midnight = clockHandPalette(AppTheme.Midnight)
        val graphite = clockHandPalette(AppTheme.Graphite)
        assertNotEquals(midnight.hour, graphite.hour)
        assertNotEquals(midnight.minute, graphite.minute)
        assertTrue(midnight.glowMul > graphite.glowMul)
    }
}
