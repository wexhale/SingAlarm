package com.singalarm.system

import com.singalarm.data.Alarm
import com.singalarm.data.ScheduleRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SnoozeNotificationTest {
    @Test
    fun newAlarmDefaultsToFiveMinutesThreeTimesSnooze() {
        val alarm = Alarm()
        assertEquals(300, alarm.snoozeSeconds)
        assertEquals(3, alarm.snoozeCount)
    }

    @Test
    fun buttonTextFormatsMinutesAndSeconds() {
        assertEquals("5 分钟后再响", SnoozeNotification.buttonText(300))
        assertEquals("1 分钟后再响", SnoozeNotification.buttonText(60))
        assertEquals("30 秒后再响", SnoozeNotification.buttonText(30))
        assertEquals("90 秒后再响", SnoozeNotification.buttonText(90))
        assertEquals("1 秒后再响", SnoozeNotification.buttonText(0))
    }

    @Test
    fun contentTextIncludesRelativeDurationAndClockTime() {
        val zone = ZoneId.of("Asia/Shanghai")
        val trigger = Instant.parse("2026-12-05T15:34:00Z").toEpochMilli() // 23:34 CST
        assertEquals(
            "5 分钟后（23:34）再次响铃",
            SnoozeNotification.contentText(300, trigger, zone)
        )
        assertEquals(
            "30 秒后（23:34）再次响铃",
            SnoozeNotification.contentText(30, trigger, zone)
        )
    }

    @Test
    fun titleFallsBackWhenAlarmLabelIsBlank() {
        assertEquals("起床", SnoozeNotification.title(Alarm(label = "起床")))
        assertEquals("跟唱闹钟", SnoozeNotification.title(Alarm(label = "")))
        assertEquals("跟唱闹钟", SnoozeNotification.title(Alarm(label = "   ")))
    }

    @Test
    fun notificationIdsAreIsolatedAndAvoidForegroundId() {
        val id1 = SnoozeNotification.notificationId(1L)
        val id2 = SnoozeNotification.notificationId(2L)
        assertNotEquals(id1, id2)
        assertNotEquals(42, id1)
        assertNotEquals(42, id2)
        assertNotEquals(42, SnoozeNotification.notificationId(0L))
    }

    @Test
    fun clearNapClearsOnlySnoozeStateAndPreservesNextSchedule() {
        val alarm = Alarm(id = 7L, enabled = true, revision = 4L)
        val record = ScheduleRecord.fromAlarm(
            alarm = alarm,
            nextTriggerAtMillis = 1_000_000L,
            napTriggerAtMillis = 500_000L,
            napCount = 2
        )
        val cleared = clearNap(record)
        assertNull(cleared.napTriggerAtMillis)
        assertEquals(0, cleared.napCount)
        assertEquals(1_000_000L, cleared.nextTriggerAtMillis)
        assertEquals(true, cleared.enabled)
        assertEquals(4L, cleared.revision)
    }
}
