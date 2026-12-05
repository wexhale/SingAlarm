package com.singalarm.system

import android.content.SharedPreferences
import com.singalarm.data.Alarm
import com.singalarm.data.normalizeForRinging
import com.singalarm.data.ScheduleIndexCodec
import java.util.logging.Logger

internal fun queueRecord(alarm: Alarm, at: Long, tries: Int) =
    RingQueueRecord("ring:$at:${alarm.id}", alarm, tries, alarm.durationSeconds * 1000L, 0, 0)

internal fun RingQueueRecord.cancelledByDeletion(id: Long, oldRevision: Long, activeKey: String?) =
    alarmSnapshot.id == id && alarmSnapshot.revision <= oldRevision && sessionKey != activeKey

internal fun Alarm.sessionAlarm(lockedAtStart: Boolean): Alarm =
    if (lockedAtStart && singing) copy(ringUri = "", snoozeCount = 0, singing = false)
    else normalizeForRinging()

internal fun orderedQueue(records: List<RingQueueRecord>): List<RingQueueRecord> =
    records.filter { row ->
        val parts = row.sessionKey.split(':')
        val valid = parts.size == 3 && parts[0] == "ring" && parts[1].toLongOrNull() != null &&
            parts[2].toLongOrNull() == row.alarmSnapshot.id
        if (!valid) Logger.getLogger("RingQueue").warning("Skipping invalid session key")
        valid
    }.distinctBy { it.sessionKey }.sortedWith(compareBy({ it.sessionKey.split(':')[1].toLong() }, { it.alarmSnapshot.id }))

internal fun hasQueuedRing(values: Map<String, *>): Boolean {
    val json = values[ScheduleIndexCodec.QUEUE_KEY] as? String
    if (json != null && orderedQueue(ScheduleIndexCodec.decodeQueue(json)).isNotEmpty()) return true
    return values.any { (key, value) -> key.startsWith("ring:") && (value as? String)?.unpack() != null }
}

internal fun sessionTemplate(context: android.content.Context, key: String) =
    java.io.File(context.filesDir, "session-${java.util.UUID.nameUUIDFromBytes(key.toByteArray())}.sat")

internal class RingQueue(private val prefs: SharedPreferences) {
    fun edit(change: (MutableList<RingQueueRecord>) -> Unit): List<RingQueueRecord> = synchronized(AlarmScheduler) {
        val values = prefs.all
        val json = values[ScheduleIndexCodec.QUEUE_KEY] as? String
        val records = json?.let(ScheduleIndexCodec::decodeQueue).orEmpty().toMutableList()
        val editor = prefs.edit()
        for (key in values.keys.filter { it.startsWith("ring:") }) {
            val alarm = (values[key] as? String)?.unpack()
            if (alarm != null) records.add(RingQueueRecord(key, alarm, values["tries$key"] as? Int ?: 0,
                alarm.durationSeconds * 1000L, values["progress$key"] as? Long ?: 0, values["end$key"] as? Long ?: 0))
            editor.remove(key).remove("tries$key").remove("progress$key").remove("end$key")
        }
        change(records)
        orderedQueue(records).also {
            if (it.none { row -> row.sessionKey == values["activeRing"] }) {
                editor.remove("activeRing").remove("activeMedia").remove("lockedRing")
            }
            check(editor.putString(ScheduleIndexCodec.QUEUE_KEY, ScheduleIndexCodec.encodeQueue(it)).commit())
        }
    }
}

internal class SessionDuration(val key: String, private var remaining: Long) {
    private var since: Long? = null
    fun update(callbackKey: String, running: Boolean, now: Long): Long? {
        if (callbackKey != key) return null
        since?.let { remaining = (remaining - (now - it)).coerceAtLeast(0) }
        since = if (running) now else null
        return remaining
    }
}
