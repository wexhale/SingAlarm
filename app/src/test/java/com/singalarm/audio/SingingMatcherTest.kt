package com.singalarm.audio

import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class SingingMatcherTest {
    private fun app021Resource(name: String) =
        requireNotNull(javaClass.getResourceAsStream("/APP-021/$name"))

    private val app021Pcm by lazy {
        java.util.zip.ZipInputStream(app021Resource("audio.zip")).use { zip ->
            buildMap { while (true) put((zip.nextEntry ?: break).name, zip.readBytes()) }
        }
    }

    private fun readPcm16(name: String): ShortArray {
        val bytes = app021Pcm.getValue(name)
        val buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return ShortArray(bytes.size / 2) { buf.short }
    }

    @Test fun app021ParameterVersionAndToleranceEndpoints() {
        assertEquals("app-021-candidate-1", StreamingSingingMatcher.PARAMETER_VERSION)
        assertEquals(150.0, StreamingSingingMatcher.tolCents(1), 1e-6)
        assertEquals(120.0, StreamingSingingMatcher.tolCents(30), 1e-6)
        assertEquals(120.0, StreamingSingingMatcher.tolCents(31), 1e-6)
        assertEquals(85.0, StreamingSingingMatcher.tolCents(60), 1e-6)
        assertEquals(85.0, StreamingSingingMatcher.tolCents(61), 1e-6)
        assertEquals(50.0, StreamingSingingMatcher.tolCents(100), 1e-6)
    }

    @Test fun app021GoldenVectorsMatchPythonSliceBySlice() {
        val lines = app021Resource("golden.txt").bufferedReader().use { it.readLines() }
            .filter { it.isNotBlank() }
        assertTrue(lines.size >= 6)
        for (line in lines) {
            val parts = line.split('|')
            val name = parts[0]
            val vol = parts[1].toInt()
            val diff = parts[2].toInt()
            val durMs = parts[3].toLong()
            val pitches = parts[4].split(',').map(String::toFloat).toFloatArray()
            val expectedSlices = parts[5].split(';')
            val ref = readPcm16("${name}_ref.pcm")
            val mic = readPcm16("${name}_mic.pcm")
            for (chunk in listOf(320, 1024)) {
                val matcher = StreamingSingingMatcher(ref, pitches, 40, vol, diff, durMs)
                val rows = mutableListOf<SingingSlice>()
                for (pos in 0 until mic.size step chunk) {
                    val size = minOf(chunk, mic.size - pos)
                    matcher.process(mic, pos, size, 0L, pos.toLong(), pos / 16.0, pos + size == mic.size) {
                        rows += it
                    }
                    // Duplicate block must be ignored
                    matcher.process(mic, pos, size, 0L, pos.toLong(), pos / 16.0) {
                        fail("duplicate block emitted for $name")
                    }
                }
                assertEquals("$name chunk=$chunk slice count", expectedSlices.size, rows.size)
                for (i in expectedSlices.indices) {
                    val (expValid, expTotal, expUnlocked, expIvs) = expectedSlices[i].split(':')
                    val row = rows[i]
                    assertEquals("$name[$i] valid", expValid == "1", row.valid)
                    assertEquals("$name[$i] totalSamples", expTotal.toLong(), row.totalSamples)
                    assertEquals("$name[$i] unlocked", expUnlocked == "1", row.unlocked)
                    val actualIvs = row.intervals.joinToString("&") { "${it.firstSample}-${it.endSample}" }
                    assertEquals("$name[$i] intervals", expIvs, actualIvs)
                }
            }
        }
    }

    @Test fun app021StaleGenerationAndEmptyNaturalEndHandledSafely() {
        val ref = readPcm16("late_std_v20_d35_ref.pcm")
        val mic = readPcm16("late_std_v20_d35_mic.pcm")
        val pitches = FloatArray(90) { i ->
            val tMs = i * 40
            when {
                tMs in 1400 until 2200 -> 220f
                tMs in 2240 until 3000 -> 260f
                else -> 0f
            }
        }
        val matcher = StreamingSingingMatcher(ref, pitches, 40, 20, 35, 10000)
        val phrases = mutableListOf<SingingPhrase>()
        matcher.process(mic, 0, mic.size, 1L, 0L, 0.0, naturalEnd = false) { phrases += it.phrases }
        // Empty-read naturalEnd settles any pending phrase exactly once
        matcher.process(mic, 0, 0, 1L, mic.size.toLong(), mic.size / 16.0, naturalEnd = true) { phrases += it.phrases }
        val settledCount = phrases.size
        matcher.process(mic, 0, 0, 1L, mic.size.toLong(), mic.size / 16.0, naturalEnd = true) {
            fail("ended generation must not emit again")
        }
        matcher.process(mic, 0, 160, 0L, 0L, 0.0) {
            fail("stale generation must not emit")
        }
        assertEquals(2, settledCount)
        assertTrue(phrases.all { it.passed })
    }

    @Test fun app021RealTimeLatencyWithinBudget() {
        val ref = readPcm16("vibrato_v0_d5_ref.pcm")
        val mic = readPcm16("vibrato_v0_d5_mic.pcm")
        val noise = ShortArray(mic.size) { ((it * 1103515245 + 12345) ushr 16).toShort() }
        val pitches = FloatArray(80) { 220f }

        // Locked workload (200 slices = 2.0 s audio)
        val lockedMatcher = StreamingSingingMatcher(ref, pitches, 40, 0, 5, 10000)
        val t0 = System.nanoTime()
        lockedMatcher.process(mic, 0, mic.size, 0L, 0L, 0.0, true) {}
        val lockedMsPerSlice = (System.nanoTime() - t0) / 1_000_000.0 / (mic.size / 160)

        // Continuously unaligned workload (200 slices = 2.0 s audio)
        val unalignedMatcher = StreamingSingingMatcher(ref, pitches, 40, 0, 5, 10000)
        val t1 = System.nanoTime()
        unalignedMatcher.process(noise, 0, noise.size, 0L, 0L, 0.0, true) {}
        val unalignedMsPerSlice = (System.nanoTime() - t1) / 1_000_000.0 / (noise.size / 160)

        assertTrue("locked latency ${lockedMsPerSlice}ms/slice exceeds budget", lockedMsPerSlice < 5.0)
        assertTrue("unaligned latency ${unalignedMsPerSlice}ms/slice exceeds budget", unalignedMsPerSlice < 5.0)
    }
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
