package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Test

class LaunchIntroTest {
    @Test fun timingMatchesAnimationAndSoundCues() {
        val durations = mapOf(LaunchStyle.Ring to 4390, LaunchStyle.Together to 4170, LaunchStyle.Sequential to 5370)
        assertEquals(2, LaunchStyle.Ring.clockSeconds)
        assertEquals(2000, LaunchStyle.Ring.drawEnd)
        for ((style, duration) in durations) {
            val timing = BrandTiming(style)
            assertEquals(if (style == LaunchStyle.Ring) 0 else 280, style.flashStart - style.drawEnd)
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
            assertEquals(rate * BrandTiming(style).duration / 1000, pcm.size)
            assertTrue(pcm.maxOf { abs(it.toInt()) } in 20000..32000)
            assertTrue(pcm.takeLast(rate / 100).all { abs(it.toInt()) < 32 })
            if (style != LaunchStyle.Ring) {
                val scan = style.drawEnd * rate / 1000 until style.flashStart * rate / 1000
                assertTrue(scan.map { abs(pcm[it].toInt()) }.average() > 1000)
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
