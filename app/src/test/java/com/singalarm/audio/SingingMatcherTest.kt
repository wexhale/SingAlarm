package com.singalarm.audio

import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class SingingMatcherTest {
    private val random = Random(31)
    private val reference = ShortArray(80000) { (random.nextInt(20000) - 10000).toShort() }
    private val model = MelodyTemplate(reference, FloatArray(reference.size / 320) { 220f })

    @Test fun toleranceControlsStatusAndAccumulation() {
        for (frequency in listOf(234, 265)) {
            val pcm = ShortArray(320) { i ->
                (reference[i] + 5500 * sin(2 * PI * frequency * i / 8000)).toInt().toShort()
            }
            for (tolerance in listOf(.01, .10, .30)) {
                val frame = SingingMatcher(model, 40, -38.0, tolerance).process(pcm, 8000, 0, 0)
                val expected = tolerance == .30 || (frequency == 234 && tolerance == .10)
                assertEquals(expected, frame.unlocked)
                assertEquals(if (expected) 40L else 0L, frame.totalMs)
                assertEquals(if (expected) "旋律匹配 · 有效跟唱" else "旋律未匹配，请跟随原曲旋律", frame.status)
            }
        }
    }

    @Test fun referenceOnlyNeverUnlocks() {
        val matcher = SingingMatcher(model, 40, -38.0)
        for (start in reference.indices step 320) {
            val frame = matcher.process(reference.copyOfRange(start,start+320), 8000, 850L + start/8, start/8L)
            assertEquals(0L, frame.totalMs)
            assertFalse(frame.unlocked)
        }
    }

    @Test fun isolatedHitsNeverAccumulateAndDiscontinuitiesResetConfirmation() {
        fun runTrial(reset: String): Long {
            val matcher = SingingMatcher(model, 5000, -38.0)
            var total = 0L
            for (frame in 0 until 10) {
                val pos = frame * 40L + if (reset == "seek" && frame >= 5) 1200 else 0
                val start = pos.toInt() * 8
                val sing = reset != "isolated" || frame % 3 == 0
                val pcm = ShortArray(320) { i ->
                    val voice = if (sing) 5500 * sin(2 * PI * 225 * i / 8000) else 0.0
                    (reference[start+i] + voice).toInt().toShort()
                }
                total = matcher.process(pcm, 8000, frame * 40L, pos,
                    paused = reset == "pause" && frame == 5).totalMs
            }
            return total
        }
        assertEquals(400L, runTrial("continuous"))
        for (condition in listOf("seek", "pause", "isolated")) {
            assertEquals(condition, 0L, runTrial(condition))
        }
    }

    @Test fun validIntervalsSurvivePauseAndUnlockOnce() {
        val matcher = SingingMatcher(model, 10000, -38.0)
        var events = 0
        for (start in reference.indices step 320) {
            val position = start/8L
            val clock = 850 + position + if (position >= 6000) 60000 else 0
            val pcm = ShortArray(320) { i ->
                (reference[start+i] + 5500 * sin(2*PI*225*(start+i)/8000)).toInt().toShort()
            }
            val frame = matcher.process(pcm, 8000, clock, position)
            val expected = when (position) {
                in 0L until 200L -> 0L
                in 6000L until 6200L -> 6000L
                else -> position + 40
            }
            assertEquals(expected, frame.totalMs)
            if (frame.unlocked) events++
            assertFalse(matcher.process(pcm, 8000, clock, position).unlocked)
        }
        assertEquals(1, events)
    }

    @Test fun templatePreservesReferenceAndPitches() {
        val file = File.createTempFile("singalarm",".sat")
        try {
            model.save(file)
            val reread = MelodyTemplate.load(file)
            assertArrayEquals(reference, reread.reference)
            assertArrayEquals(model.pitches, reread.pitches, 0f)
        } finally { file.delete() }
    }
}
