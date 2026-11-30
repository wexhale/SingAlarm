package com.singalarm.ui

import com.singalarm.data.Alarm
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiContractSmokeTest {
    @Test fun intervalHintSkipsTheNextMatchingDay() {
        val alarm = Alarm(hour = 8, repeat = "每隔N天", interval = 3,
            anchorDay = LocalDate.parse("2026-01-01").toEpochDay(),
            skipAt = Instant.parse("2026-01-04T08:00:00Z").toEpochMilli())
        val now = Instant.parse("2026-01-02T00:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-01-07T08:00:00Z").toEpochMilli(),
            alarm.nextOccurrence(now, ZoneId.of("UTC")))
    }

    @Test fun emptyWeekdaySelectionHasNoCountdown() {
        assertNull(Alarm(repeat = "自定义", weekdays = 0).nextOccurrence(0, ZoneId.of("UTC")))
    }

    @Test fun wheelChangesAtHalfARowAndClampsTheLastItem() {
        for (height in listOf(44, 48)) {
            assertEquals(3, wheelSelection(3, height / 2 - 1, height, 10))
            assertEquals(4, wheelSelection(3, height / 2, height, 10))
            assertEquals(9, wheelSelection(9, height / 2, height, 10))
        }
    }
}
