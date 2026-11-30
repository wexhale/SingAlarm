package com.singalarm.system

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal class OccurrenceCalculator(
    private val hour: Int,
    private val minute: Int,
    private val repeat: String,
    private val weekdays: Int,
    interval: Int,
    private val anchorDay: Long,
    private val zoneId: ZoneId,
    private val skipAt: Long = 0,
    skipLocalDate: String? = null,
    skipZoneId: String? = null,
) {
    companion object {
        val intervalRange = 1..3660
    }

    private val period = interval.coerceIn(intervalRange)
    private val skippedDate = skipLocalDate?.let(LocalDate::parse)
        ?: skipZoneId?.takeIf { skipAt != 0L }?.let {
            Instant.ofEpochMilli(skipAt).atZone(ZoneId.of(it)).toLocalDate()
        }

    private fun matches(date: LocalDate): Boolean = when (repeat) {
        "工作日" -> date.dayOfWeek.value <= 5
        "周末" -> date.dayOfWeek.value >= 6
        "自定义" -> weekdays and (1 shl (date.dayOfWeek.value - 1)) != 0
        "每隔N天" -> (date.toEpochDay() - anchorDay) % period == 0L
        else -> true
    }

    private fun trigger(date: LocalDate): Long {
        val local = date.atTime(hour, minute)
        val rules = zoneId.rules
        val offset = rules.getValidOffsets(local).firstOrNull()
        if (offset != null) return local.toInstant(offset).toEpochMilli()
        val gap = requireNotNull(rules.getTransition(local))
        return gap.dateTimeAfter.toInstant(gap.offsetAfter).toEpochMilli()
    }

    private fun skipped(date: LocalDate, at: Long) =
        if (skippedDate != null) date == skippedDate else skipAt != 0L && at == skipAt

    fun next(afterMillis: Long): Long? {
        val today = Instant.ofEpochMilli(afterMillis).atZone(zoneId).toLocalDate()
        // Allow for today's time having passed and one skipped recurrence.
        val horizon = if (repeat == "每隔N天") 2 * period else 14
        for (offset in 0..horizon) {
            val date = today.plusDays(offset.toLong())
            if (!matches(date)) continue
            val at = trigger(date)
            if (at <= afterMillis) continue
            if (!skipped(date, at)) return at
            if (repeat == "仅一次") return null
        }
        return null
    }

    fun ringsOn(date: LocalDate, afterMillis: Long): Boolean {
        if (!matches(date)) return false
        val at = trigger(date)
        if (at <= afterMillis || skipped(date, at)) return false
        return repeat != "仅一次" || next(afterMillis) == at
    }
}
