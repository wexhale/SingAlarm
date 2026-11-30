package com.singalarm.system

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class OccurrenceCalculatorTest {
    private fun ms(value: String) = Instant.parse(value).toEpochMilli()
    private fun rule(repeat: String = "每天", hour: Int = 7, minute: Int = 0,
                     zone: String = "UTC", weekdays: Int = 0, interval: Int = 1,
                     anchor: String = "2024-02-28", skipAt: Long = 0,
                     skipDate: String? = null, skipZone: String? = null) =
        OccurrenceCalculator(hour, minute, repeat, weekdays, interval, LocalDate.parse(anchor).toEpochDay(),
            ZoneId.of(zone), skipAt, skipDate, skipZone)

    @Test fun springGapUsesFirstValidMinute() {
        val alarm = rule(hour = 2, minute = 30, zone = "America/New_York")
        assertEquals(ms("2026-03-08T07:00:00Z"), alarm.next(ms("2026-03-08T05:00:00Z")))
    }

    @Test fun fallOverlapRingsOnlyAtFirstOffset() {
        val alarm = rule(hour = 1, minute = 30, zone = "America/New_York")
        val first = ms("2026-11-01T05:30:00Z")
        assertEquals(first, alarm.next(first - 1))
        assertEquals(ms("2026-11-02T06:30:00Z"), alarm.next(first))
    }

    @Test fun anchorTodayChangesAtTriggerMinute() {
        val alarm = rule("每隔N天", interval = 100)
        val date = LocalDate.parse("2024-02-28")
        val at = ms("2024-02-28T07:00:00Z")
        assertTrue(alarm.ringsOn(date, at - 1))
        assertEquals(at, alarm.next(at - 1))
        assertFalse(alarm.ringsOn(date, at))
        assertEquals(ms("2024-06-07T07:00:00Z"), alarm.next(at))
    }

    @Test fun intervalCrossesShortMonthsAndLeapDay() {
        for ((anchor, expected) in listOf("2023-02-28" to "2023-03-01",
            "2024-02-28" to "2024-02-29", "2024-02-29" to "2024-03-01",
            "2024-01-31" to "2024-02-01")) {
            val alarm = rule("每隔N天", anchor = anchor, interval = 0)
            assertEquals(ms(expected + "T07:00:00Z"), alarm.next(ms(anchor + "T07:00:00Z")))
        }
    }

    @Test fun maximumIntervalSurvivesOneSkippedPeriod() {
        val anchor = LocalDate.parse("2024-02-28")
        fun trigger(offset: Long) = ms(anchor.plusDays(offset).toString() + "T07:00:00Z")
        val alarm = rule("每隔N天", interval = 4000, skipAt = trigger(3660))
        assertEquals(trigger(7320), alarm.next(trigger(0)))
    }

    @Test fun weekdayWeekendAndCustomMask() {
        val friday = ms("2026-11-27T07:00:00Z")
        assertEquals(ms("2026-11-30T07:00:00Z"), rule("工作日").next(friday))
        assertEquals(ms("2026-11-28T07:00:00Z"), rule("周末").next(friday))
        assertEquals(ms("2026-11-29T07:00:00Z"), rule("自定义", weekdays = 65).next(friday))
        assertNull(rule("自定义", weekdays = 0).next(friday))
    }

    @Test fun skipPreservesOriginalLocalDateAfterTravel() {
        val oldTrigger = ms("2026-11-30T23:00:00Z") // Dec 1, 07:00 in Shanghai
        val before = ms("2026-12-01T10:00:00Z")
        for (date in listOf("2026-12-01", null)) {
            val alarm = rule("仅一次", zone = "America/New_York", skipAt = oldTrigger,
                skipDate = date, skipZone = "Asia/Shanghai")
            assertNull(alarm.next(before))
            assertFalse(alarm.ringsOn(LocalDate.parse("2026-12-01"), before))
        }
        val daily = rule(zone = "America/New_York", skipAt = oldTrigger,
            skipDate = "2026-12-01", skipZone = "Asia/Shanghai")
        assertEquals(ms("2026-12-02T12:00:00Z"), daily.next(before))
    }
}
