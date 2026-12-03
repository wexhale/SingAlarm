package com.singalarm.ui

import com.singalarm.data.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class RingtoneGroupsTest {
    @Test fun groupsByAnalysisAndLocalCreationDay() {
        val zone = ZoneId.of("Asia/Shanghai")
        val tracks = listOf("pending", "unknown", "early", "late", "prior").map {
            Track(it, it, if (it == "pending") "分析中" else "就绪")
        }
        val times = mapOf(
            "early" to Instant.parse("2026-12-03T16:00:00Z"),
            "late" to Instant.parse("2026-12-03T20:00:00Z"),
            "prior" to Instant.parse("2026-12-03T15:59:59Z")
        )
        val groups = groupRingtones(tracks, times, zone)
        assertEquals(listOf(true, false), groups.keys.toList())
        val ready = groups.getValue(true)
        val day = LocalDate.of(2026, 12, 4)
        assertEquals(listOf(day, day.minusDays(1), null), ready.keys.toList())
        assertEquals(listOf("late", "early"), ready.getValue(day).map { it.uri })
        assertEquals("unknown", ready.getValue(null).single().uri)
        val analyzed = groupRingtones(tracks.map { it.copy(status = "就绪") }, times, zone)
        assertEquals(setOf(true), analyzed.keys)
        assertEquals(setOf("pending", "unknown"), analyzed.getValue(true).getValue(null).map { it.uri }.toSet())
    }
}
