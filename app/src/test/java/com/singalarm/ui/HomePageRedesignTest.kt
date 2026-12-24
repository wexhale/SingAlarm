package com.singalarm.ui

import com.singalarm.data.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePageRedesignTest {
    @Test
    fun formatCountdownHmsFormatsHoursMinutesAndSeconds() {
        assertEquals("00:00:01", formatCountdownHms(0L))
        assertEquals("00:00:01", formatCountdownHms(-500L))
        assertEquals("00:00:01", formatCountdownHms(400L))
        assertEquals("00:00:45", formatCountdownHms(45_000L))
        assertEquals("00:46:05", formatCountdownHms((46 * 60 + 5) * 1000L))
        assertEquals("22:46:05", formatCountdownHms((22 * 3600 + 46 * 60 + 5) * 1000L))
        assertEquals("72:15:08", formatCountdownHms((72 * 3600 + 15 * 60 + 8) * 1000L))
    }

    @Test
    fun homeRingtoneLabelStripsClipRangeSuffix() {
        assertEquals("1361828", homeRingtoneLabel("1361828•00:00-02:54"))
        assertEquals("晴天", homeRingtoneLabel("晴天·00:42-01:30"))
        assertEquals("清晨海风", homeRingtoneLabel("清晨海风"))
        assertEquals("", homeRingtoneLabel(""))
    }

    @Test
    fun alarmWeekdayMaskMapsWorkdaysAndCustomOnly() {
        assertEquals(0b0011111, alarmWeekdayMask(Alarm(repeat = "工作日")))
        assertEquals(0b1010101, alarmWeekdayMask(Alarm(repeat = "自定义", weekdays = 0b1010101)))
        assertNull(alarmWeekdayMask(Alarm(repeat = "仅一次")))
        assertNull(alarmWeekdayMask(Alarm(repeat = "每天")))
        assertNull(alarmWeekdayMask(Alarm(repeat = "每隔N天", interval = 2)))
    }

    @Test
    fun floatingBallSnapChoosesNearestHorizontalEdgeAndClampsY() {
        val left = FloatingAddBallPosition.snap(
            centerX = 120f,
            topY = 200f,
            stageWidth = 400f,
            stageHeight = 700f,
            ballSizePx = 54f,
            marginPx = 16f
        )
        assertTrue(left.dockLeft)
        assertTrue(left.yFraction in 0f..1f)

        val rightBottom = FloatingAddBallPosition.snap(
            centerX = 280f,
            topY = 999f,
            stageWidth = 400f,
            stageHeight = 700f,
            ballSizePx = 54f,
            marginPx = 16f
        )
        assertFalse(rightBottom.dockLeft)
        assertEquals(1f, rightBottom.yFraction, 0.0001f)

        val rightTop = FloatingAddBallPosition.snap(
            centerX = 200f,
            topY = -50f,
            stageWidth = 400f,
            stageHeight = 700f,
            ballSizePx = 54f,
            marginPx = 16f
        )
        assertFalse(rightTop.dockLeft)
        assertEquals(0f, rightTop.yFraction, 0.0001f)
    }
}
