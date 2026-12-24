package com.singalarm.system

import com.singalarm.R
import com.singalarm.data.Alarm
import com.singalarm.ui.PermissionStatus
import com.singalarm.ui.pendingPermissionCount
import com.singalarm.ui.permissionSummaryCounts
import com.singalarm.ui.writeAlarmVolume
import org.junit.Assert.*
import org.junit.Test

class SettingsPermissionTest {
    private val all = AlarmAccess(notifications = true, exact = true, microphone = true)

    @Test fun pendingCountExcludesOptionalAudioPermission() {
        val audio = PermissionStatus(ready = false, optional = true)
        assertEquals(R.string.perm_state_optional, audio.labelRes)
        assertEquals(R.string.perm_state_granted, PermissionStatus(ready = true, optional = true).labelRes)
        assertEquals(0, pendingPermissionCount(listOf(audio, PermissionStatus(ready = true))))
        assertEquals(1, pendingPermissionCount(listOf(audio, PermissionStatus(ready = false))))
        assertEquals(1 to 1, permissionSummaryCounts(listOf(audio, PermissionStatus(ready = true))))
        assertEquals(1 to 2, permissionSummaryCounts(listOf(audio, PermissionStatus(ready = true), PermissionStatus(ready = false))))
        assertEquals(0 to 1, permissionSummaryCounts(listOf(PermissionStatus(ready = true, optional = true), PermissionStatus(ready = false))))
    }

    @Test fun channelAndAppSwitchIndependentlyGateLegacyNotificationAccess() {
        val granted = PermissionGrantState.GRANTED
        val denied = PermissionGrantState.DENIED
        val states = AlarmPermissionStates(granted, granted, PermissionGrantState.NOT_APPLICABLE, granted, denied, denied)
        assertTrue(states.access().notifications)
        assertTrue(states.access().fullScreenIntent)
        assertFalse(states.access().microphone)
        assertFalse(states.copy(channel = denied).access().notifications)
        assertFalse(states.copy(notifications = denied).access().notifications)
        assertFalse(states.copy(fullScreen = denied).access().fullScreenIntent)
    }

    @Test fun fullScreenAccessIsRecommendedAndAllowsRestoreWhenMissing() {
        val partial = all.copy(fullScreenIntent = false)
        assertTrue(all.recommendedMissing().isEmpty())
        assertEquals(listOf(RequiredPermission.FULL_SCREEN), partial.recommendedMissing())
        assertTrue(partial.missing(true).isEmpty())
        assertTrue(partial.canRestore(Alarm(enabled = true, singing = true), false))
    }

    @Test fun ordinaryAndSingingRequireDifferentPermissions() {
        val partial = all.copy(microphone = false)
        assertTrue(partial.canRestore(Alarm(), false))
        assertEquals(listOf(RequiredPermission.MICROPHONE), partial.missing(true))
        assertFalse(partial.canRestore(Alarm(singing = true), false))
        assertFalse(all.copy(notifications = false).canRestore(Alarm(), false))
    }

    @Test fun revokedExactAccessBlocksSnoozeAfterOneShotWasConsumed() {
        val consumed = Alarm(enabled = false)
        val revoked = all.copy(exact = false)
        assertFalse(revoked.canRestore(consumed, true))
        assertTrue(revoked.canRestore(consumed, false))
        assertTrue(all.canRestore(consumed, true))
    }

    @Test fun grantingAccessDoesNotAutomaticallyRestorePendingAlarm() {
        val pending = Alarm(enabled = false, pendingPermission = true)
        assertFalse(all.canRestore(pending, true))
        assertFalse(all.canRestore(pending, false))
        assertTrue(all.canRestore(pending.copy(enabled = true, pendingPermission = false), false))
    }

    @Test fun pendingRevisionRejectsBothPreviouslyRegisteredBroadcasts() {
        val alarm = Alarm(id = 7, revision = 2)
        val previous = com.singalarm.data.ScheduleRecord.fromAlarm(alarm, 150, 200, 1)
        val pending = alarm.copy(enabled = false, pendingPermission = true, revision = 3)
        val row = plan(pending, previous, 100, java.time.ZoneOffset.UTC)
        assertNull(row.nextTriggerAtMillis)
        assertNull(row.napTriggerAtMillis)
        assertFalse(row.matchesTrigger(false, 150, 2))
        assertFalse(row.matchesTrigger(true, 200, 2))
        assertFalse(row.matchesTrigger(true, 200, 3))
    }

    @Test fun volumeShowsZeroAndReadsBackSystemRejections() {
        var actual = 4
        assertEquals(0 to true, writeAlarmVolume(0, { actual = it }, { actual }))
        assertEquals(0 to false, writeAlarmVolume(3, {}, { actual }))
        assertEquals(0 to false, writeAlarmVolume(3, { throw SecurityException() }, { actual }))
    }
}
