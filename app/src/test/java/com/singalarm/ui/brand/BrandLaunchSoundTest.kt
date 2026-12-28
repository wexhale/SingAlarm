package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class BrandLaunchSoundTest {
    private val sampleRate = 44100

    private fun windowRms(pcm: ShortArray, startMs: Int, durationMs: Int): Double {
        val startFrame = (sampleRate.toLong() * startMs / 1000).toInt()
        val countFrames = (sampleRate.toLong() * durationMs / 1000).toInt()
        var sumSq = 0.0
        var count = 0
        for (frame in startFrame until (startFrame + countFrames)) {
            val idx = frame * 2
            if (idx + 1 < pcm.size) {
                val l = pcm[idx].toDouble() / 32768.0
                val r = pcm[idx + 1].toDouble() / 32768.0
                sumSq += (l * l + r * r) * 0.5
                count++
            }
        }
        return if (count > 0) sqrt(sumSq / count) else 0.0
    }

    @Test fun allStylesSynthesizeExpectedLengthStereoPcm() {
        for (style in LaunchStyle.entries) {
            val timing = BrandTiming(style)
            val pcm = synthesizeLaunchSoundPcm(style, sampleRate)
            val expectedSamples = (sampleRate.toLong() * timing.duration / 1000).toInt() * 2
            assertEquals("style=$style", expectedSamples, pcm.size)
            assertTrue("style=$style peak", pcm.maxOf { abs(it.toInt()) } > 20000)
        }
    }

    @Test fun ringHasThreeUniformTicksNoLockAndS3BrandMotif() {
        val pcm = synthesizeLaunchSoundPcm(LaunchStyle.Ring, sampleRate)
        val t1 = windowRms(pcm, 500, 45)
        val t2 = windowRms(pcm, 1500, 45)
        val t3 = windowRms(pcm, 2500, 45)
        assertTrue("first tick audible", t1 > 0.05)
        assertEquals("ticks 1 and 2 uniform", t1, t2, 0.002)
        assertEquals("ticks 2 and 3 uniform", t2, t3, 0.002)

        // No lock or snap sound during flashStart (3250ms) before titleStart (3570ms)
        val flashRms = windowRms(pcm, 3250, 280)
        assertTrue("flashStart silent without lock/snap, got $flashRms", flashRms < 0.001)

        // S3 3-note brand melody rings out at titleStart (3570ms)
        val motifRms = windowRms(pcm, 3570, 1400)
        assertTrue("brand motif audible, got $motifRms", motifRms > 0.05)
    }

    @Test fun togetherHasOnlyOneClockTickAndS3BrandMotif() {
        val pcm = synthesizeLaunchSoundPcm(LaunchStyle.Together, sampleRate)
        val tick1 = windowRms(pcm, 605, 45)
        val silentWhereTick2Was = windowRms(pcm, 1199, 60)
        assertTrue("single tick at 605ms audible", tick1 > 0.05)
        assertTrue("no second tick at 1199ms, got $silentWhereTick2Was", silentWhereTick2Was < 0.001)

        // S3 brand motif at titleStart (1780 + 320 = 2100ms)
        val motifRms = windowRms(pcm, 2100, 1400)
        assertTrue("brand motif audible, got $motifRms", motifRms > 0.05)
    }

    @Test fun sequentialHasSingleTickServoAndS3BrandMotif() {
        val pcm = synthesizeLaunchSoundPcm(LaunchStyle.Sequential, sampleRate)
        assertTrue("single tick at 500ms audible", windowRms(pcm, 500, 45) > 0.05)
        assertTrue("servo audible during wave draw", windowRms(pcm, 1200, 1200) > 0.02)
        // S3 brand motif at titleStart (2980 + 320 = 3300ms)
        assertTrue("brand motif audible", windowRms(pcm, 3300, 1400) > 0.05)
    }
}
