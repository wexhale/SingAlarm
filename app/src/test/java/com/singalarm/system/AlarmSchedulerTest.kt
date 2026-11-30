package com.singalarm.system

import com.singalarm.data.Alarm
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.TimeZone

class AlarmSchedulerTest {
    private fun instant(s:String)=Instant.parse(s).toEpochMilli()
    private fun zone(name:String,body:()->Unit) {
        val old=TimeZone.getDefault()
        try { TimeZone.setDefault(TimeZone.getTimeZone(name)); body() } finally { TimeZone.setDefault(old) }
    }
    @Test fun intervalRetainsAnchorAcrossMonthAndSkip()=zone("Asia/Shanghai") {
        val a=Alarm(hour=7,repeat="每隔N天",interval=2,anchorDay=LocalDate.parse("2026-11-29").toEpochDay())
        val after=instant("2026-11-29T01:00:00Z")
        val first=instant("2026-11-30T23:00:00Z")
        assertEquals(first,AlarmScheduler.next(a,after))
        assertEquals(instant("2026-12-02T23:00:00Z"),AlarmScheduler.next(a.copy(skipAt=first),after))
    }
    @Test fun daylightSavingGapAndOverlap()=zone("America/New_York") {
        assertEquals(instant("2026-03-08T07:30:00Z"),AlarmScheduler.next(
            Alarm(hour=2,minute=30),instant("2026-03-08T05:00:00Z")))
        assertEquals(instant("2026-11-02T06:30:00Z"),AlarmScheduler.next(
            Alarm(hour=1,minute=30),instant("2026-11-01T05:31:00Z")))
    }
    @Test fun skippedOneShotHasNoNextOccurrence()=zone("UTC") {
        val a=Alarm(hour=8,skipAt=instant("2026-12-01T08:00:00Z"))
        assertNull(AlarmScheduler.next(a,instant("2026-12-01T07:59:00Z")))
    }
}
