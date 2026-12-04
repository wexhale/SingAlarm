package com.singalarm.system

import com.singalarm.data.Alarm
import com.singalarm.data.ScheduleIndexCodec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingActivityStateTest {
    @Test fun notificationOpenedAfterBackgroundCompletionClosesWithoutBinding() {
        RingSessionBus.publish(null)
        assertTrue(RingSessionBus.activityState.value.shouldFinish { error("queue already resolved") })
    }

    @Test fun coldStartWaitsOnlyWithAPersistedRing() {
        val initial = RingActivityState(null, awaitingRestore = true)
        val record = queueRecord(Alarm(id = 7), at = 123, tries = 0)
        val queue = mapOf(ScheduleIndexCodec.QUEUE_KEY to ScheduleIndexCodec.encodeQueue(listOf(record)))
        assertFalse(initial.shouldFinish { hasQueuedRing(queue) })
        assertTrue(initial.shouldFinish { hasQueuedRing(emptyMap<String, Any>()) })
    }

    @Test fun restoredQueueWithNoEligibleRowsEndsTheWait() {
        val waiting = RingActivityState(null, awaitingRestore = true)
        assertFalse(waiting.shouldFinish { true })
        RingSessionBus.publish(null)
        assertTrue(RingSessionBus.activityState.value.shouldFinish { true })
    }
}
