package com.singalarm.system

import com.singalarm.data.Alarm
import com.singalarm.data.ScheduleCoordinator
import com.singalarm.data.ScheduleRecord
import com.singalarm.data.completeDeletion
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.TimeZone

class AlarmSchedulerTest {
    @Test fun failedRepeatReservationConsumesTriggerButKeepsCurrentRevision() {
        val alarm = Alarm(id = 3, revision = 7, singing = true, repeat = "每天")
        val row = ScheduleRecord.fromAlarm(alarm, 100L, null, 0)
        var revoked = false
        val fired = row.consumeTrigger(false, 200L, { false }) { revoked = true }
        assertTrue(revoked)
        assertFalse(fired.matchesTrigger(false, 100L, alarm.revision))
        assertEquals(row.alarm(), fired.alarm())
        assertNull(fired.nextTriggerAtMillis)
    }

    @Test fun consumedOneShotNeedsNoPermissionForAnotherReservation() {
        val alarm = Alarm(repeat = "仅一次", singing = true)
        val row = ScheduleRecord.fromAlarm(alarm, 100L, null, 0)
        val fired = row.consumeTrigger(false, null, { error("unexpected reservation") }) { fail() }
        assertEquals(alarm.revision, fired.consumedRevision)
    }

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
        assertEquals(instant("2026-03-08T07:00:00Z"),AlarmScheduler.next(
            Alarm(hour=2,minute=30),instant("2026-03-08T05:00:00Z")))
        assertEquals(instant("2026-11-02T06:30:00Z"),AlarmScheduler.next(
            Alarm(hour=1,minute=30),instant("2026-11-01T05:31:00Z")))
    }
    @Test fun skippedOneShotHasNoNextOccurrence()=zone("UTC") {
        val a=Alarm(hour=8,skipAt=instant("2026-12-01T08:00:00Z"))
        assertNull(AlarmScheduler.next(a,instant("2026-12-01T07:59:00Z")))
    }

    @Test fun disabledConsumedOneShotKeepsOnlyItsLiveNap() {
        val a = Alarm(enabled = false, revision = 3)
        val old = ScheduleRecord.fromAlarm(a, 90, 200, 2, a.revision)
        val row = plan(a.copy(revision = 4), old, 100, ZoneOffset.UTC)
        assertNull(row.nextTriggerAtMillis)
        assertEquals(200L, row.napTriggerAtMillis)
        assertEquals(2, row.napCount)
        assertNull(plan(a, old, 200, ZoneOffset.UTC).napTriggerAtMillis)
    }

    @Test fun migrationPreservesValidMultiKeyRecordsAroundCorruption() {
        val a = Alarm(id = 2, revision = 3)
        val records = migrateLegacyIndex(mapOf(
            "alarm1" to "malformed", "alarm2" to a.pack(), "next2" to 100L,
            "nap2" to 200L, "count2" to 1, "consumed2" to 3L,
            "alarm3" to a.copy(id = 3, hour = 29).pack(),
            "ring:100:2" to a.pack(), "alarm4" to a.copy(id = 4).pack()
        ))
        assertEquals(listOf(2L, 4L), records.map { it.alarmId })
        assertEquals(ScheduleRecord.fromAlarm(a, 100, 200, 1, 3), records.first())
    }

    @Test fun timezoneChangeKeepsSkippedLocalDateAfterUnlock() {
        val a = Alarm(hour = 7, skipAt = instant("2026-11-30T23:00:00Z"))
        val before = instant("2026-11-30T22:00:00Z")
        val original = plan(a, null, before, ZoneId.of("Asia/Shanghai"))
        val moved = plan(a, original, before, ZoneOffset.UTC)
        assertEquals(instant("2026-12-01T07:00:00Z"), moved.skipAt)
        val unlocked = plan(a, moved, instant("2026-12-01T06:00:00Z"), ZoneOffset.UTC)
        assertEquals(moved.skipAt, unlocked.skipAt)
        assertNull(unlocked.nextTriggerAtMillis)
    }

    @Test fun concurrentReconciliationCannotRestoreOlderRevision() = runBlocking {
        val zone = ZoneOffset.UTC
        var row = ScheduleRecord.fromAlarm(Alarm(revision = 1))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val save = launch {
            ScheduleCoordinator.serial {
                entered.complete(Unit)
                release.await()
                row = plan(Alarm(revision = 2, label = "edited"), row, 0, zone)
            }
        }
        entered.await()
        val reconcile = launch(start = CoroutineStart.UNDISPATCHED) {
            ScheduleCoordinator.serial { row = plan(Alarm(revision = 1), row, 0, zone) }
        }
        release.complete(Unit)
        joinAll(save, reconcile)
        assertEquals(2L, row.revision)
        assertEquals("edited", row.label)
    }

    @Test fun interruptedDeletionCanReplayBeforeRemovingRoomRow() = runBlocking {
        val events = mutableListOf<String>()
        val failed = runCatching {
            completeDeletion({ events.add("dequeue") }, { error("interrupted") }, { events.add("delete") })
        }
        assertTrue(failed.isFailure)
        completeDeletion({ events.add("dequeue") }, { events.add("cancel") }, { events.add("delete") })
        assertEquals(listOf("dequeue", "dequeue", "cancel", "delete"), events)
    }
}
