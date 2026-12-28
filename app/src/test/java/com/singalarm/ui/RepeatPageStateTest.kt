package com.singalarm.ui

import com.singalarm.data.Alarm
import com.singalarm.data.AlarmRepeat
import com.singalarm.system.DateFormatting
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatPageStateTest {

    @Test
    fun displayOrderPlacesSundayFirst() {
        assertArrayEquals(intArrayOf(6, 0, 1, 2, 3, 4, 5), WEEKDAY_DISPLAY_ORDER)
    }

    @Test
    fun displayMaskReflectsEachRepeatRule() {
        assertEquals(REPEAT_WEEKDAYS_NONE, repeatDisplayWeekdayMask("仅一次", 0b0011111))
        assertEquals(REPEAT_WEEKDAYS_NONE, repeatDisplayWeekdayMask("每隔N天", 0b0011111))
        assertEquals(REPEAT_WEEKDAYS_EVERY_DAY, repeatDisplayWeekdayMask("每天", 0))
        assertEquals(REPEAT_WEEKDAYS_WORKDAYS, repeatDisplayWeekdayMask("工作日", 0))
        assertEquals(REPEAT_WEEKDAYS_WEEKEND, repeatDisplayWeekdayMask("周末", 0))
        assertEquals(0b0010101, repeatDisplayWeekdayMask("自定义", 0b0010101))
        assertFalse(isWeekdayRepeatRule(AlarmRepeat.ONCE))
        assertFalse(isWeekdayRepeatRule(AlarmRepeat.INTERVAL_DAYS))
        assertTrue(isWeekdayRepeatRule(AlarmRepeat.DAILY))
        assertTrue(isWeekdayRepeatRule(AlarmRepeat.WEEKDAYS))
        assertTrue(isWeekdayRepeatRule(AlarmRepeat.WEEKENDS))
        assertTrue(isWeekdayRepeatRule(AlarmRepeat.CUSTOM))
    }

    @Test
    fun togglingFromNonWeekdayRuleStartsFromEmptyMask() {
        val once = Alarm(repeat = AlarmRepeat.ONCE, weekdays = REPEAT_WEEKDAYS_WORKDAYS)
        val afterWed = toggleRepeatWeekday(once, 2)
        assertEquals(AlarmRepeat.CUSTOM, afterWed.repeat)
        assertEquals(1 shl 2, afterWed.weekdays)

        val interval = Alarm(repeat = AlarmRepeat.INTERVAL_DAYS, interval = 3, weekdays = REPEAT_WEEKDAYS_WORKDAYS)
        val afterMon = toggleRepeatWeekday(interval, 0)
        assertEquals(AlarmRepeat.CUSTOM, afterMon.repeat)
        assertEquals(1 shl 0, afterMon.weekdays)
    }

    @Test
    fun togglingWeekdaysSnapsBackToPresets() {
        val workdays = Alarm(repeat = AlarmRepeat.WEEKDAYS, weekdays = 0)
        val monToSat = toggleRepeatWeekday(workdays, 5)
        assertEquals(AlarmRepeat.CUSTOM, monToSat.repeat)
        assertEquals(0b0111111, monToSat.weekdays)

        val everyDay = toggleRepeatWeekday(monToSat, 6)
        assertEquals(AlarmRepeat.DAILY, everyDay.repeat)
        assertEquals(REPEAT_WEEKDAYS_EVERY_DAY, everyDay.weekdays)

        val withoutSun = toggleRepeatWeekday(everyDay, 6)
        assertEquals(AlarmRepeat.CUSTOM, withoutSun.repeat)
        assertEquals(0b0111111, withoutSun.weekdays)

        val backToWorkdays = toggleRepeatWeekday(withoutSun, 5)
        assertEquals(AlarmRepeat.WEEKDAYS, backToWorkdays.repeat)
        assertEquals(REPEAT_WEEKDAYS_WORKDAYS, backToWorkdays.weekdays)

        val onlySat = Alarm(repeat = AlarmRepeat.CUSTOM, weekdays = 1 shl 5)
        val weekend = toggleRepeatWeekday(onlySat, 6)
        assertEquals(AlarmRepeat.WEEKENDS, weekend.repeat)
        assertEquals(REPEAT_WEEKDAYS_WEEKEND, weekend.weekdays)

        val onlyMon = Alarm(repeat = AlarmRepeat.CUSTOM, weekdays = 1 shl 0)
        val once = toggleRepeatWeekday(onlyMon, 0)
        assertEquals(AlarmRepeat.ONCE, once.repeat)
    }

    @Test
    fun paintSwipeAppliesTargetStateAndRestoresRememberedWeekdays() {
        var alarm = Alarm(repeat = AlarmRepeat.ONCE, weekdays = 0)
        for (day in 0..4) {
            alarm = setRepeatWeekday(alarm, day, true)
        }
        assertEquals(AlarmRepeat.WEEKDAYS, alarm.repeat)
        assertEquals(REPEAT_WEEKDAYS_WORKDAYS, alarm.weekdays)

        val switchedToOnce = alarm.copy(repeat = AlarmRepeat.ONCE)
        val restored = restoreRepeatWeekdays(switchedToOnce)
        assertEquals(AlarmRepeat.WEEKDAYS, restored.repeat)
        assertEquals(REPEAT_WEEKDAYS_WORKDAYS, restored.weekdays)

        val emptyOnce = Alarm(repeat = AlarmRepeat.ONCE, weekdays = 0)
        assertEquals(AlarmRepeat.WEEKDAYS, restoreRepeatWeekdays(emptyOnce).repeat)

        val erased = setRepeatWeekday(setRepeatWeekday(Alarm(repeat = AlarmRepeat.WEEKENDS), 5, false), 6, false)
        assertEquals(AlarmRepeat.ONCE, erased.repeat)
    }

    @Test
    fun slotMappingAndWeekdayScaleRatesAreBoundedAndMonotonic() {
        assertEquals(0, weekdaySlotForOffset(-20f, 700))
        assertEquals(0, weekdaySlotForOffset(50f, 700))
        assertEquals(3, weekdaySlotForOffset(350f, 700))
        assertEquals(6, weekdaySlotForOffset(699f, 700))
        assertEquals(6, weekdaySlotForOffset(900f, 700))

        var prevSelect = 0f
        for (slot in 0..6) {
            val selectRate = weekdayScaleRate(slot, selected = true)
            val deselectRate = weekdayScaleRate(slot, selected = false)
            assertTrue("selectRate out of SoundPool range: $selectRate", selectRate in 0.5f..2.0f)
            assertTrue("deselectRate out of SoundPool range: $deselectRate", deselectRate in 0.5f..2.0f)
            assertTrue("selectRate should ascend across slots", selectRate > prevSelect)
            assertTrue("deselectRate should be softer/lower than selectRate", deselectRate < selectRate)
            prevSelect = selectRate
        }
    }

    @Test
    fun sundayFirstMonthGridAlignsLeadingBlanksAndDates() {
        // 2026-12-01 is Tuesday -> Sun(null), Mon(null), Tue(1)..Sat(5)
        val dec2026 = buildSundayFirstMonthGrid(YearMonth.of(2026, 12))
        assertEquals(5, dec2026.size)
        assertTrue(dec2026.all { it.size == 7 })
        assertNull(dec2026[0][0])
        assertNull(dec2026[0][1])
        assertEquals(LocalDate.of(2026, 12, 1), dec2026[0][2])
        assertEquals(DayOfWeek.TUESDAY, dec2026[0][2]?.dayOfWeek)
        assertEquals(LocalDate.of(2026, 12, 31), dec2026[4][4])
        assertNull(dec2026[4][5])
        assertNull(dec2026[4][6])

        // 2026-11-01 is Sunday -> zero leading blanks
        val nov2026 = buildSundayFirstMonthGrid(YearMonth.of(2026, 11))
        assertEquals(LocalDate.of(2026, 11, 1), nov2026[0][0])
        assertEquals(DayOfWeek.SUNDAY, nov2026[0][0]?.dayOfWeek)

        assertEquals("2026年12月", DateFormatting.formatYearMonth(YearMonth.of(2026, 12), Locale.CHINA))
        assertEquals("2026年12月", DateFormatting.formatYearMonth(YearMonth.of(2026, 12), Locale.JAPAN))
        assertEquals("2026년 12월", DateFormatting.formatYearMonth(YearMonth.of(2026, 12), Locale.KOREA))
        assertEquals("Dec 2026", DateFormatting.formatYearMonth(YearMonth.of(2026, 12), Locale.US))
    }

    @Test
    fun ringDayBrightAlphaSpansWideGradientWithAdaptiveTextContrast() {
        assertEquals(1.0f, ringDayBrightAlpha(0, 31, isNext = true), 0.0001f)
        assertEquals(0.86f, ringDayBrightAlpha(0, 1, isNext = false), 0.0001f)
        val first = ringDayBrightAlpha(0, 31, isNext = false)
        val mid = ringDayBrightAlpha(15, 31, isNext = false)
        val last = ringDayBrightAlpha(30, 31, isNext = false)
        assertEquals(0.90f, first, 0.0001f)
        assertEquals(0.35f, last, 0.0001f)
        assertTrue(first > mid && mid > last)
        assertTrue(ringDayUsesDarkText(1.0f))
        assertTrue(ringDayUsesDarkText(first))
        assertTrue(ringDayUsesDarkText(mid))
        assertTrue(ringDayUsesDarkText(last))
    }
}
