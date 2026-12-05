package com.singalarm.system

import com.singalarm.data.Alarm
import org.junit.Assert.*
import org.junit.Test

class DeletedSongSessionTest {
    private val alarm = Alarm(id = 3, revision = 7, singing = true, ringUri = "song", snoozeCount = 3)

    @Test fun onlyStartedSessionSurvivesForInvalidRevision() {
        val active = queueRecord(alarm, 500, 1)
        val waiting = queueRecord(alarm, 600, 0)
        val next = queueRecord(alarm.copy(revision = 8), 700, 0)
        val other = queueRecord(alarm.copy(id = 4), 500, 0)
        val rows = listOf(active, waiting, next, other)
        val kept = rows.filterNot { it.cancelledByDeletion(3, 7, active.sessionKey) }
        assertEquals(listOf(active, next, other), kept)
        assertEquals(kept, kept.filterNot { it.cancelledByDeletion(3, 7, active.sessionKey) })
        assertTrue(active.cancelledByDeletion(3, 7, null))
    }

    @Test fun rebuiltSessionUsesItsOriginalBootDecision() {
        val locked = alarm.sessionAlarm(true)
        assertFalse(locked.singing)
        assertEquals("", locked.ringUri)
        assertEquals(0, locked.snoozeCount)
        assertEquals(alarm.revision, locked.revision)
        assertEquals(alarm, alarm.sessionAlarm(false))
    }
}
