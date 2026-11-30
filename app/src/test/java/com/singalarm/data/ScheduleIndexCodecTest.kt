package com.singalarm.data

import com.singalarm.system.RingQueueRecord
import java.io.ByteArrayOutputStream
import java.io.InvalidClassException
import java.io.ObjectOutputStream
import org.junit.Assert.*
import org.junit.Test

class ScheduleIndexCodecTest {
    private val alarm = Alarm(45, 22, 56, false, "interval", 103, 9, 1000, 78,
        "line\n\",{}\\\t铃", "content://track", false, true, 12, 135, 89, 3, 6)
    private val schedule = ScheduleRecord.fromAlarm(alarm, Long.MAX_VALUE, 789, 1, 5,
        "2027-03-01", "Asia/Shanghai")
    private val queue = RingQueueRecord("ring:123:45", alarm, 2, 300, 200, 890)
    private val codec = ScheduleIndexCodec

    @Test fun fullScheduleAndNullFieldsRoundTrip() {
        val records = listOf(schedule, ScheduleRecord.fromAlarm(alarm))
        assertEquals(records, codec.decodeSchedule(codec.encodeSchedule(records)))
    }

    @Test fun skipsDamagedItemsBetweenValidRecords() {
        val item = codec.encodeSchedule(listOf(schedule)).removeSurrounding("[", "]")
        val bad = item.replace("\"hour\":22", "\"hour\":24")
        assertNotEquals(item, bad)
        assertEquals(listOf(schedule, schedule), codec.decodeSchedule("[$item,{},$bad,false,$item]"))
    }

    @Test fun queueSkipsInvalidSnapshotAndKeepsOrder() {
        val second = queue.copy(sessionKey = "second")
        val items = codec.encodeQueue(listOf(queue, second))
        assertEquals(listOf(queue, second), codec.decodeQueue("[{\"alarmSnapshot\":null}," + items.drop(1)))
    }

    @Test fun rejectsForeignClassAndOversizedInput() {
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(java.util.Date(0)) }
        assertThrows(InvalidClassException::class.java) { codec.decodeLegacyAlarm(bytes.toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { codec.decodeLegacyAlarm(ByteArray(65537)) }
    }
}
