package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Test

class LaunchIntroTest {
    @Test fun timingMatchesAnimationAndSoundCues() {
        val durations = mapOf(LaunchStyle.Ring to 5640, LaunchStyle.Together to 4170, LaunchStyle.Sequential to 5370)
        assertEquals(3, LaunchStyle.Ring.clockSeconds)
        assertEquals(3000, LaunchStyle.Ring.drawEnd)
        for ((style, duration) in durations) {
            val timing = BrandTiming(style)
            assertEquals(if (style == LaunchStyle.Ring) 250 else 280, style.flashStart - style.drawEnd)
            assertEquals(style.flashStart + 320, timing.titleStart)
            assertEquals(timing.titleStart + 320, timing.titleEnd)
            assertEquals(timing.titleEnd + 450, timing.shineEnd)
            assertEquals(timing.shineEnd + 1200, timing.holdEnd)
            assertEquals(duration, timing.duration)
        }
    }

    @Test fun seededInitialChoicesCoverAllStyles() {
        assertEquals(LaunchStyle.entries.toSet(), (0..63).map { pickInitialLaunchStyle(Random(it)) }.toSet())
    }

    @Test fun pcmMatchesTimelineAndHasHeadroomAndQuietTail() {
        val rate = 44100
        for (style in LaunchStyle.entries) {
            val pcm = synthesizeLaunchSoundPcm(style, rate)
            assertEquals(2 * (rate * BrandTiming(style).duration / 1000), pcm.size)
            assertTrue(pcm.maxOf { abs(it.toInt()) } in 20000..32000)
            assertTrue(pcm.takeLast(2 * rate / 100).all { abs(it.toInt()) < 32 })
            fun energy(startMs: Int, endMs: Int, channel: Int): Double =
                (rate * startMs / 1000 until rate * endMs / 1000).sumOf { frame ->
                    val sample = pcm[2 * frame + channel].toDouble()
                    sample * sample
                }
            if (style == LaunchStyle.Ring) {
                for (channel in 0..1) {
                    assertEquals("Ring silent before first tick", 0.0, energy(0, 500, channel), 0.0)
                    for (start in listOf(500, 1500, 2500)) {
                        assertEquals("quiet before tick at $start", 0.0, energy(start - 1, start, channel), 0.0)
                        assertTrue("tick at $start", energy(start, start + 1, channel) > 0.0)
                    }
                }
            }
            if (style == LaunchStyle.Together) {
                for (channel in 0..1) {
                    assertEquals("Together silent before single tick", 0.0, energy(0, 605, channel), 0.0)
                    assertTrue("single tick at 605", energy(605, 606, channel) > 0.0)
                    assertEquals("Together quiet where old second tick was", 0.0, energy(1199, 1260, channel), 0.0)
                }
            }
            if (style != LaunchStyle.Ring) {
                val start = style.drawEnd
                val end = style.flashStart
                val mid = (start + end) / 2
                assertTrue("$style scan starts left", energy(start, mid, 0) > energy(start, mid, 1))
                // The reference pans across the 130 ms tail as well as the visible scan.
                val exit = (mid + end) / 2
                assertTrue("$style scan ends right", energy(exit, end, 1) > energy(exit, end, 0))
            }
        }
    }

    @Test fun emptyInstallationCreatesPending() {
        assertEquals(IntroEntry.CreatePending, introEntry(null, false))
    }

    @Test fun interruptedInstallationOnlyPrompts() {
        assertEquals(IntroEntry.Prompt, introEntry("pending", true))
    }

    @Test fun completedAndUnknownStatesOpenApp() {
        for (state in listOf("done", "future")) {
            assertEquals(IntroEntry.OpenApp, introEntry(state, false))
        }
    }

    @Test fun existingInstallationMigratesToDone() {
        assertEquals(IntroEntry.Migrate, introEntry(null, true))
    }

    @Test fun animationIsOptIn() {
        assertEquals(false, DEFAULT_BRAND_ANIMATION)
    }
}
