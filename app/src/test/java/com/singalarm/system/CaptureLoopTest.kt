package com.singalarm.system

import com.singalarm.audio.*
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class CaptureLoopTest {
    @Test fun playbackJitterKeepsGenerationAndOnlyLoopSettles() {
        val clock = CaptureTimeline(1000)
        val first = clock.block(920, 640)
        val next = clock.block(958, 640)
        assertEquals(first.generation, next.generation)
        assertEquals(960.0, next.clipMs, 0.0)
        val wrapped = clock.block(2, 640)
        assertTrue(wrapped.endsPrevious)
        assertEquals(0L, wrapped.firstSample)
        val seek = clock.block(700, 640)
        assertFalse(seek.endsPrevious)
        assertTrue(seek.generation > wrapped.generation)
    }
    @Test fun releaseTimeoutKeepsNextMicrophoneWaiting() {
        val reading = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val allowRelease = CountDownLatch(1)
        val openedNext = CountDownLatch(1)
        val mic = object : AudioCaptureSource {
            override fun start() = true
            override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
                reading.countDown()
                check(stopped.await(3, TimeUnit.SECONDS))
                return -1
            }
            override fun stop() = stopped.countDown()
            override fun release() { check(allowRelease.await(3, TimeUnit.SECONDS)) }
        }
        val first = CaptureLoop { mic }
        val worker = first.start({ false }, {}, {})
        assertTrue(reading.await(2, TimeUnit.SECONDS))
        first.requestStop()
        assertTrue(stopped.await(2, TimeUnit.SECONDS))
        val next = CaptureLoop { openedNext.countDown(); mic }
        val second = next.start({ false }, {}, {})
        try {
            val start = System.nanoTime()
            assertFalse(AudioCaptureCoordinator.awaitRelease(300))
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000)
            assertEquals(1L, openedNext.count)
        } finally { allowRelease.countDown() }
        assertTrue(openedNext.await(2, TimeUnit.SECONDS))
        worker.join(2000)
        second.join(2000)
        assertTrue(AudioCaptureCoordinator.awaitRelease(0))
    }

    @Test fun everyCaptureConditionIsRequired() {
        fun allowed(missing: Int) = canCapture(missing != 0, missing != 1, missing == 2,
            missing != 3, missing != 4, missing == 5, missing != 6)
        assertTrue(allowed(-1))
        for (condition in 0..6) assertFalse(allowed(condition))
    }

    @Test fun persistedSettingsMapToMatcherUnits() {
        for ((p, db) in listOf(0 to -50.0, 20 to -38.0, 100 to -10.0))
            assertEquals(db, volumePercentToMinDbfs(p), 0.0)
        for ((p, tolerance) in listOf(1 to .01, 10 to .10, 30 to .30))
            assertEquals(tolerance, pitchPercentToTolerance(p), 0.0)
    }

    @Test fun mismatchAndInterruptionsFreezeUntilNextValidFrame() {
        val random = Random(31)
        val reference = ShortArray(320) { (random.nextInt(20000) - 10000).toShort() }
        val matcher = SingingMatcher(MelodyTemplate(reference, floatArrayOf(220f)), 80, -38.0)
        fun frame(time: Long, hz: Int, clip: Long, paused: Boolean = false): MatchFrame {
            val pcm = ShortArray(320) { i ->
                (reference[i] + 5500 * sin(2 * PI * hz * i / 8000)).toInt().toShort()
            }
            return matcher.process(pcm, 8000, time, clip, paused)
        }
        assertEquals(40L, frame(0, 220, 0).totalMs)
        assertEquals(40L, frame(40, 300, 0).totalMs)
        assertEquals(40L, frame(240, 220, -1).totalMs)
        assertEquals(40L, frame(60240, 220, 0, true).totalMs)
        assertTrue(frame(60280, 220, 0).unlocked)
    }

    @Test fun alarmVolumeChangeAdvancesGenerationForRecalibration() {
        val random = Random(11)
        val ref = MelodyTemplate(ShortArray(16000) { (random.nextInt(16000) - 8000).toShort() }, FloatArray(50) { 220f })
        var posMs = 0L
        var streamVol = 5
        val scorer = RingScorer(object : PlaybackClock {
            override fun currentPositionMs(nowMonoNs: Long) = posMs
        }, ref, SingingSettings(0, 0), 5000L) { streamVol }
        val block = ShortArray(640)
        val first = scorer.score(block, false)
        posMs += 40
        val same = scorer.score(block, false)
        assertEquals(first.last().generation, same.last().generation)
        streamVol = 10
        posMs += 40
        val recal = scorer.score(block, false)
        assertTrue("volume change must advance generation", recal.last().generation > same.last().generation)
    }
}
