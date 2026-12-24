package com.singalarm.ui

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class WheelPickerTest {
    @Test fun draftUsesCurrentMinuteAndPreferences() {
        for (now in listOf(LocalTime.of(9, 17, 48), LocalTime.MIDNIGHT, LocalTime.of(23, 59))) {
            val draft = newAlarmDraft(now, "ring", true, false, 25)
            assertEquals(now.hour, draft.hour)
            assertEquals(now.minute, draft.minute)
            assertEquals("ring", draft.ringUri)
            assertTrue(draft.singing)
            assertFalse(draft.vibration)
            assertEquals(25, draft.targetSeconds)
        }
    }

    @Test fun draftDefaultsSingingOffAndFormatsRingSeconds() {
        val draft = newAlarmDraft(LocalTime.of(7, 30), "ring", vibration = true, targetSeconds = 15)
        assertFalse(draft.singing)
        assertEquals("5\"", formatEditorDurationSeconds(5))
        assertEquals("15\"", formatEditorDurationSeconds(15))
        assertEquals("60\"", formatEditorDurationSeconds(60))
    }

    @Test fun roundsAtHalfRowAndClampsToEnds() {
        assertEquals(0, wheelSelection(-1, 0, 44, 24))
        assertEquals(5, wheelSelection(5, 22, 45, 24))
        assertEquals(6, wheelSelection(5, 23, 45, 24))
        assertEquals(6, wheelSelection(5, 22, 44, 24))
        assertEquals(23, wheelSelection(23, 30, 44, 24))
    }

    @Test fun throttleUsesElapsedTimeSinceLastEmission() {
        assertTrue(shouldEmitWheelTick(0, Long.MIN_VALUE))
        assertFalse(shouldEmitWheelTick(134, 100))
        assertTrue(shouldEmitWheelTick(135, 100))
        assertTrue(shouldEmitWheelTick(150, 100))
    }

    @Test fun tickIsADecayingTransientWithMatchingWavHeader() {
        val rate = 44100
        val samples = synthesizeClockTickPcm(rate)
        assertTrue(samples.size * 1000 / rate in 15..30)
        fun energy(segment: List<Short>) = segment.sumOf { it.toDouble() * it }
        assertTrue(energy(samples.take(samples.size / 4)) > energy(samples.takeLast(samples.size / 4)))
        val bytes = buildMonoPcm16Wav(samples, rate)
        val wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals(bytes.size - 8, wav.getInt(4))
        assertEquals("WAVEfmt ", String(bytes, 8, 8))
        assertEquals(1, wav.getShort(20).toInt())
        assertEquals(1, wav.getShort(22).toInt())
        assertEquals(rate, wav.getInt(24))
        assertEquals(16, wav.getShort(34).toInt())
        assertEquals("data", String(bytes, 36, 4))
        assertEquals(samples.size * 2, wav.getInt(40))
        assertEquals(44 + samples.size * 2, bytes.size)
        samples.forEachIndexed { index, sample -> assertEquals(sample, wav.getShort(44 + index * 2)) }
    }
}
