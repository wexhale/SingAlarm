package com.singalarm.audio

import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class SingingMatcherTest {
    @Test fun selfPitchAcrossNoteAndPhraseBoundaries() {
        val pitches = FloatArray(54) { i ->
            val cents = listOf(0, 60, 80, 100).getOrElse(i) { 120 }
            (400 * Math.pow(2.0, cents / 1200.0)).toFloat()
        }
        val base = pcm("speaker")
        val ref = pcm("reference")
        val reference = ShortArray(pitches.size * 320) { ref[it % ref.size] }
        var phase = 0.0
        val recording = ShortArray(reference.size * 2) { i ->
            // Brief reference-only slices refresh alignment during the sustained note.
            val refresh = i < 160 || (i / 160 >= 30 && (i / 160 - 30) % 40 == 0)
            val voice = if (refresh) 0.0 else 8192 * sin(phase)
            val sample = base[i % base.size] + voice
            phase += 2 * PI * pitches[i / 640] / 16000
            sample.toInt().toShort()
        }
        val matcher = StreamingSingingMatcher(reference, pitches, 40, 0, 100, 10000)
        val passed = mutableListOf<Boolean>()
        matcher.process(recording, 0, recording.size, 0, 0, 0.0, true) { row ->
            passed += row.phrases.map { it.passed }
        }
        assertEquals(listOf(true, true), passed)
    }

    @Test fun phraseVolumeCredit() {
        val recording = pcm("speaker")
        for (i in 3200 until 11200) {
            val voice = if (i < 4800) (8192 * sin(2*PI*400*(i-3200)/16000)).toInt()
                else if (i % 2 == 0) 8192 else -8192
            recording[i] = (recording[i] + voice).toShort()
        }
        for ((pitch, expected) in listOf(400f to 6400L, 530f to 0L)) {
            val pitches = FloatArray(100) { if (it in 20 until 60) pitch else 0f }
            val matcher = StreamingSingingMatcher(pcm("reference"), pitches, 10, 0, 1, 10000)
            matcher.process(recording, 0, recording.size, 0, 0, 0.0, true) {}
            assertEquals(expected, matcher.totalSamples)
        }
        val base = pcm("speaker")
        val ref = pcm("reference")
        val adjacent = ShortArray(base.size*3) { base[it % base.size] }
        for (i in 33600 until 35200) {
            adjacent[i] = (adjacent[i] + if (i % 2 == 0) 8192 else -8192).toShort()
        }
        for (start in listOf(3200, 35200)) recording.copyInto(adjacent, start, 3200, 9600)
        val matcher = StreamingSingingMatcher(ShortArray(ref.size*3) { ref[it % ref.size] },
            FloatArray(300) { if (it in 20 until 260) 400f else 0f }, 10, 0, 1, 10000)
        val intervals = mutableListOf<SingingInterval>()
        matcher.process(adjacent, 0, adjacent.size, 0, 0, 0.0, true) { intervals += it.intervals }
        assertEquals(listOf(3200L until 9600L, 33600L until 41600L).flatMap { range ->
            (range step 160).map { SingingInterval(it, it+160) }
        }, intervals)
    }

    @Test fun expiredAlignmentAndStaleGenerationCannotCreditSamples() {
        val reference = ShortArray(12000) { random.nextInt(4000).toShort() }
        val matcher = StreamingSingingMatcher(reference, floatArrayOf(), 10, 0, 0, 10000)
        val ring = ShortArray(160) { i ->
            if (i % 2 == 0) reference[i/2]
            else ((reference[i/2] + reference[i/2+1]) / 2).toShort()
        }
        matcher.process(ring, 0, 160, 0, 0, 0.0) { assertNotNull(it.offsetMs) }
        val noise = ShortArray(160) { if (it % 2 == 0) 16000 else -16000 }
        for (i in 1..60) {
            matcher.process(noise, 0, 160, 0, i*160L, i*10.0) {
                assertEquals(minOf(i, 50)*160L, it.totalSamples)
                assertEquals(i <= 50, it.valid)
            }
        }
        matcher.process(ring, 0, 160, 1, 0, 0.0) { assertEquals(8000L, it.totalSamples) }
        matcher.process(noise, 0, 160, 0, 9760, 610.0) { fail("stale generation emitted") }
        matcher.process(noise, 0, 160, 1, 160, 10.0) { assertEquals(8160L, it.totalSamples) }
    }

    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/APP-007/$name"))
    private val waves by lazy {
        java.util.zip.ZipInputStream(resource("audio.zip")).use { zip ->
            buildMap { while (true) put((zip.nextEntry ?: break).name, zip.readBytes()) }
        }
    }
    private fun pcm(name: String): ShortArray {
        val buffer = java.nio.ByteBuffer.wrap(waves.getValue("$name.wav")).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.position(44) // K01 emits canonical mono PCM16 WAVE
        return ShortArray(buffer.remaining() / 2) { buffer.short }
    }

    @Test fun lowOctaveSinging() {
        val recording = pcm("speaker")
        for (i in 0 until 6400) {
            recording[3200+i] = (recording[3200+i] + 8192 * sin(2*PI*80*i/16000)).toInt().toShort()
        }
        val pitches = FloatArray(100) { if (it in 20 until 60) 160f else 0f }
        val matcher = StreamingSingingMatcher(pcm("reference"), pitches, 10, 0, 60, 10000)
        matcher.process(recording, 0, recording.size, 0, 0, 0.0, naturalEnd = true) {}
        assertTrue("credited samples = ${matcher.totalSamples}", matcher.totalSamples > 5000)
    }

    // oracle.txt projects the K01 input/expected JSON without Android's JVM JSON stubs.
    @Test fun frozenPythonReplays() {
        val reference = pcm("reference")
        for (line in resource("oracle.txt").bufferedReader().use { it.readLines() }) {
            val (name, difficulty, pitches, segments, totals) = line.split('|')
            val expected = totals.split(',').map(String::toLong)
            val anchors = segments.split(';').map { it.split(',').map(String::toInt) }
            val recording = pcm(name)
            for (chunk in listOf(137, 1024)) for (duration in listOf(80L, 10000L)) {
                val matcher = StreamingSingingMatcher(reference, pitches.split(',').map(String::toFloat).toFloatArray(),
                    10, 0, difficulty.toInt(), duration)
                var frame = 0
                val phrases = mutableListOf<String>()
                for ((index, a) in anchors.withIndex()) {
                    val stop = anchors.getOrNull(index + 1)?.first() ?: recording.size
                    for (pos in a[0] until stop step chunk) {
                        val size = minOf(chunk, stop - pos)
                        val delta = pos - a[0]
                        matcher.process(recording, pos, size, a[2].toLong(), a[1].toLong() + delta,
                            a[3] + delta / 16.0, a[4] == 1 && pos + size == stop) { row ->
                            val cap = duration * 16
                            val total = expected[frame].coerceAtMost(cap)
                            assertEquals("$name frame $frame", total, row.totalSamples)
                            assertEquals("$name unlock $frame", total == cap &&
                                (expected.getOrNull(frame - 1) ?: 0) < cap, row.unlocked)
                            for (p in row.phrases) phrases += listOf(p.startMs, p.endMs,
                                if (p.passed) 1 else 0, row.generation, row.endSample).joinToString(",")
                            frame++
                        }
                        matcher.process(recording, pos, size, a[2].toLong(), a[1].toLong() + delta,
                            a[3] + delta / 16.0) { fail("duplicate input") }
                    }
                }
                assertEquals(expected.size, frame)
                assertEquals(name, line.substringAfterLast('|'), phrases.joinToString(";"))
            }
        }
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
