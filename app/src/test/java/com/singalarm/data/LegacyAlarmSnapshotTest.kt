package com.singalarm.data

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyAlarmSnapshotTest {
    @Test fun readsBaselineObjectStream() {
        // ObjectOutputStream output from the pre-UID, Compose-compiled Store.kt Alarm.
        val snapshot = "rO0ABXNyABhjb20uc2luZ2FsYXJtLmRhdGEuQWxhcm1/t3fZ5mpVxwIAEkoACWFuY2hvckRheUkAD2R1cmF0aW9uU2Vjb25kc1oAB2VuYWJsZWRJAARob3VySgACaWRJAAhpbnRlcnZhbEkABm1pbnV0ZUoACHJldmlzaW9uWgAHc2luZ2luZ0oABnNraXBBdEkAC3Nub296ZUNvdW50SQANc25vb3plU2Vjb25kc0kADXRhcmdldFNlY29uZHNaAAl2aWJyYXRpb25JAAh3ZWVrZGF5c0wABWxhYmVsdAASTGphdmEvbGFuZy9TdHJpbmc7TAAGcmVwZWF0cQB+AAFMAAdyaW5nVXJpcQB+AAF4cAAAAAAAAE6EAAAA8AEAAAAGAAAAAAAAACoAAAADAAAAJQAAAAAAAAAHAQAAAAAAAATSAAAAAgAAAFoAAAASAAAAAEF0AAdNb3JuaW5ndAAGd2Vla2x5dAAOY29udGVudDovL3Nvbmc="
        val alarm = ScheduleIndexCodec.decodeLegacyAlarm(Base64.getDecoder().decode(snapshot))
        assertEquals(Alarm(42, 6, 37, true, "weekly", 65, 3, 20100, 1234, "Morning",
            "content://song", false, true, 18, 240, 90, 2, 7), alarm)
        val record = ScheduleRecord.fromAlarm(alarm)
        assertEquals(42L, record.alarmId)
        assertEquals(7L, record.revision)
        assertEquals("content://song", record.ringUri)
    }
}
