package com.singalarm.data

import com.singalarm.system.RingQueueRecord
import java.io.ByteArrayInputStream
import java.io.InvalidClassException
import java.io.ObjectInputStream
import java.io.ObjectStreamClass
import java.util.logging.Logger

data class ScheduleRecord(
    val alarmId: Long,
    val revision: Long,
    val enabled: Boolean,
    val nextTriggerAtMillis: Long?,
    val napTriggerAtMillis: Long?,
    val napCount: Int,
    val consumedRevision: Long?,
    val hour: Int,
    val minute: Int,
    val repeat: String,
    val interval: Int,
    val anchorDay: Long,
    val weekdays: Int,
    val skipAt: Long,
    val skipLocalDate: String?,
    val skipZoneId: String?,
    val label: String,
    val ringUri: String,
    val vibration: Boolean,
    val singing: Boolean,
    val targetSeconds: Int,
    val durationSeconds: Int,
    val snoozeSeconds: Int,
    val snoozeCount: Int,
) {
    companion object {
        fun fromAlarm(
            alarm: Alarm,
            nextTriggerAtMillis: Long? = null,
            napTriggerAtMillis: Long? = null,
            napCount: Int = 0,
            consumedRevision: Long? = null,
            skipLocalDate: String? = null,
            skipZoneId: String? = null,
        ) = ScheduleRecord(
            alarmId = alarm.id,
            revision = alarm.revision,
            enabled = alarm.enabled,
            nextTriggerAtMillis = nextTriggerAtMillis,
            napTriggerAtMillis = napTriggerAtMillis,
            napCount = napCount,
            consumedRevision = consumedRevision,
            hour = alarm.hour,
            minute = alarm.minute,
            repeat = AlarmRepeat.normalize(alarm.repeat),
            interval = alarm.interval,
            anchorDay = alarm.anchorDay,
            weekdays = alarm.weekdays,
            skipAt = alarm.skipAt,
            skipLocalDate = skipLocalDate,
            skipZoneId = skipZoneId,
            label = alarm.label,
            ringUri = alarm.ringUri,
            vibration = alarm.vibration,
            singing = alarm.singing,
            targetSeconds = alarm.targetSeconds,
            durationSeconds = alarm.durationSeconds,
            snoozeSeconds = alarm.snoozeSeconds,
            snoozeCount = alarm.snoozeCount,
        )
    }
}

object ScheduleIndexCodec {
    const val SCHEDULE_KEY = "schedule_index_v1"
    const val QUEUE_KEY = "ring_queue_v1"

    fun encodeSchedule(records: List<ScheduleRecord>) = json(records.map { it.fields() })
    fun decodeSchedule(input: String) = decodeItems(input) { record() }

    fun encodeQueue(records: List<RingQueueRecord>) = json(records.map {
        mapOf(
            "sessionKey" to it.sessionKey,
            "alarmSnapshot" to it.alarmSnapshot.fields(),
            "tries" to it.tries,
            "remainingDurationMs" to it.remainingDurationMs,
            "accumulatedMs" to it.accumulatedMs,
            "endEpochFallback" to it.endEpochFallback
        )
    })

    fun decodeQueue(input: String) = decodeItems(input) {
        RingQueueRecord(
            string("sessionKey").also { require(it.isNotBlank()) },
            obj("alarmSnapshot").alarm(),
            int("tries").also { require(it >= 0) },
            long("remainingDurationMs").also { require(it >= 0) },
            long("accumulatedMs").also { require(it >= 0) },
            long("endEpochFallback").also { require(it >= 0) }
        )
    }

    fun decodeLegacyAlarm(bytes: ByteArray): Alarm {
        require(bytes.size <= 65536)
        return AlarmInput(bytes).use {
            val raw = it.readObject() as? Alarm ?: throw InvalidClassException("Expected Alarm")
            raw.copy(repeat = AlarmRepeat.normalize(raw.repeat))
        }
    }
}

private class AlarmInput(bytes: ByteArray) : ObjectInputStream(ByteArrayInputStream(bytes)) {
    override fun resolveClass(desc: ObjectStreamClass): Class<*> {
        if (desc.name != Alarm::class.java.name) throw InvalidClassException(desc.name)
        return Alarm::class.java
    }

    override fun resolveProxyClass(interfaces: Array<String>): Class<*> =
        throw InvalidClassException("Proxy")
}

private fun Alarm.fields() = mapOf(
    "id" to id,
    "revision" to revision,
    "enabled" to enabled,
    "hour" to hour,
    "minute" to minute,
    "repeat" to repeat,
    "interval" to interval,
    "anchorDay" to anchorDay,
    "weekdays" to weekdays,
    "skipAt" to skipAt,
    "label" to label,
    "ringUri" to ringUri,
    "vibration" to vibration,
    "singing" to singing,
    "targetSeconds" to targetSeconds,
    "durationSeconds" to durationSeconds,
    "snoozeSeconds" to snoozeSeconds,
    "snoozeCount" to snoozeCount,
)

private fun ScheduleRecord.fields() = mapOf(
    "alarmId" to alarmId,
    "revision" to revision,
    "enabled" to enabled,
    "nextTriggerAtMillis" to nextTriggerAtMillis,
    "napTriggerAtMillis" to napTriggerAtMillis,
    "napCount" to napCount,
    "consumedRevision" to consumedRevision,
    "hour" to hour,
    "minute" to minute,
    "repeat" to repeat,
    "interval" to interval,
    "anchorDay" to anchorDay,
    "weekdays" to weekdays,
    "skipAt" to skipAt,
    "skipLocalDate" to skipLocalDate,
    "skipZoneId" to skipZoneId,
    "label" to label,
    "ringUri" to ringUri,
    "vibration" to vibration,
    "singing" to singing,
    "targetSeconds" to targetSeconds,
    "durationSeconds" to durationSeconds,
    "snoozeSeconds" to snoozeSeconds,
    "snoozeCount" to snoozeCount,
)

private typealias Fields = Map<*, *>
private fun Fields.obj(key: String) = get(key) as? Fields ?: bad()
private fun Fields.string(key: String) = get(key) as? String ?: bad()
private fun Fields.boolean(key: String) = get(key) as? Boolean ?: bad()
private fun Fields.long(key: String) = get(key) as? Long ?: bad()
private fun Fields.int(key: String) = long(key).let { value ->
    value.toInt().also { require(it.toLong() == value) }
}
private fun Fields.longOrNull(key: String) = if (containsKey(key) && get(key) == null) null else long(key)
private fun Fields.stringOrNull(key: String) = if (containsKey(key) && get(key) == null) null else string(key)
private fun bad(): Nothing = throw IllegalArgumentException("Invalid index data")

private fun Fields.alarm(idKey: String = "id") = Alarm(
        id = long(idKey),
        revision = long("revision"),
        enabled = boolean("enabled"),
        hour = int("hour"),
        minute = int("minute"),
        repeat = AlarmRepeat.normalize(string("repeat")),
        interval = int("interval"),
        anchorDay = long("anchorDay"),
        weekdays = int("weekdays"),
        skipAt = long("skipAt"),
        label = string("label"),
        ringUri = string("ringUri"),
        vibration = boolean("vibration"),
        singing = boolean("singing"),
        targetSeconds = int("targetSeconds"),
        durationSeconds = int("durationSeconds"),
        snoozeSeconds = int("snoozeSeconds"),
        snoozeCount = int("snoozeCount"),
    ).also {
        require(it.hour in 0..23 && it.minute in 0..59 && it.interval in 1..3660)
        require(it.weekdays in 0..127 && it.targetSeconds > 0 && it.snoozeCount >= 0)
        require(it.durationSeconds >= 0 && it.snoozeSeconds >= 0)
    }

private fun Fields.record(): ScheduleRecord {
    return ScheduleRecord.fromAlarm(
        alarm("alarmId"),
        nextTriggerAtMillis = longOrNull("nextTriggerAtMillis"),
        napTriggerAtMillis = longOrNull("napTriggerAtMillis"),
        napCount = int("napCount").also { require(it >= 0) },
        consumedRevision = longOrNull("consumedRevision"),
        skipLocalDate = stringOrNull("skipLocalDate"),
        skipZoneId = stringOrNull("skipZoneId"),
    )
}

private fun json(value: Any?): String = when (value) {
    null, is Boolean, is Number -> value.toString()
    is String -> buildString {
        append('"')
        for (c in value) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' || c.isSurrogate() -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }
    is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") { json(it.key) + ":" + json(it.value) }
    is List<*> -> value.joinToString(prefix = "[", postfix = "]") { json(it) }
    else -> bad()
}

// Isolate array elements before parsing so a malformed field cannot discard its siblings.
private fun <T> decodeItems(input: String, decode: Fields.() -> T): List<T> {
    val array = input.trim()
    require(array.startsWith('[') && array.endsWith(']'))
    val result = mutableListOf<T>()
    var start = 1
    var depth = 0
    var quoted = false
    var escaped = false
    fun item(end: Int) {
        try {
            val fields = Reader(array.substring(start, end)).parse() as? Fields ?: bad()
            result.add(fields.decode())
        } catch (e: IllegalArgumentException) {
            Logger.getLogger("ScheduleIndexCodec").warning("Skipping invalid record at offset $start")
        }
    }
    for (i in 1 until array.lastIndex) {
        val c = array[i]
        if (quoted) {
            if (escaped) escaped = false else when (c) {
                '\\' -> escaped = true
                '"' -> quoted = false
            }
        } else when (c) {
            '"' -> quoted = true
            '{', '[' -> depth++
            '}', ']' -> depth--
            ',' -> if (depth == 0) {
                item(i)
                start = i + 1
            }
        }
    }
    if (array.substring(start, array.lastIndex).isNotBlank()) item(array.lastIndex)
    return result
}

private class Reader(private val text: String) {
    private var pos = 0
    private fun whitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun take(c: Char): Boolean {
        whitespace()
        if (text.getOrNull(pos) != c) return false
        pos++
        return true
    }

    fun parse(): Any? = value(0).also {
        whitespace()
        require(pos == text.length)
    }

    private fun value(depth: Int): Any? {
        require(depth <= 32)
        if (take('{')) {
            val fields = mutableMapOf<String, Any?>()
            if (!take('}')) {
                do {
                    require(take('"'))
                    val key = string()
                    require(take(':') && !fields.containsKey(key))
                    fields[key] = value(depth + 1)
                } while (take(','))
                require(take('}'))
            }
            return fields
        }
        if (take('[')) {
            val values = mutableListOf<Any?>()
            if (!take(']')) {
                do { values.add(value(depth + 1)) } while (take(','))
                require(take(']'))
            }
            return values
        }
        if (take('"')) return string()
        val start = pos
        while (pos < text.length && text[pos] !in ",]} \t\n\r") pos++
        return when (val token = text.substring(start, pos)) {
            "null" -> null
            "true" -> true
            "false" -> false
            else -> {
                require(integer.matches(token))
                token.toLongOrNull() ?: bad()
            }
        }
    }

    private fun string(): String = buildString {
        while (pos < text.length) {
            val c = text[pos++]
            if (c == '"') return@buildString
            require(c >= ' ')
            if (c != '\\') append(c) else when (val escape = text.getOrNull(pos++) ?: bad()) {
                '"', '/', '\\' -> append(escape)
                'b' -> append('\b')
                'f' -> append('\u000c')
                'n' -> append('\n')
                'r' -> append('\r')
                't' -> append('\t')
                'u' -> {
                    require(pos + 4 <= text.length)
                    var code = 0
                    repeat(4) { code = code * 16 + (text[pos++].digitToIntOrNull(16) ?: bad()) }
                    append(code.toChar())
                }
                else -> bad()
            }
        }
        bad()
    }

    companion object {
        private val integer = Regex("-?(0|[1-9][0-9]*)")
    }
}
