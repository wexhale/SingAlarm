package com.singalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDurationFilterTest {

    @Test
    fun matchesUsesWholeSecondClosedIntervalConsistentWithFormatDuration() {
        val exact30 = ScanDurationRange(30, 30)
        assertFalse(exact30.matches(0L))
        assertFalse(exact30.matches(29_999L))
        assertTrue(exact30.matches(30_000L))
        assertTrue(exact30.matches(30_999L))
        assertFalse(exact30.matches(31_000L))

        val unlimited = ScanDurationRange(30, null)
        assertFalse(unlimited.matches(29_999L))
        assertTrue(unlimited.matches(30_000L))
        assertTrue(unlimited.matches(3_600_000L))
    }

    @Test
    fun adjustMinAndMaxRespectBoundsAndUnlimitedTransition() {
        val atTenMin = ScanDurationRange(30, 600)
        assertTrue(atTenMin.canIncreaseMax)
        val unlimited = atTenMin.adjustMax(1)
        assertNull(unlimited.maxSec)
        assertFalse(unlimited.canIncreaseMax)
        assertTrue(unlimited.canDecreaseMax)

        // Stepping down from unlimited returns to 10:00 (600s)
        assertEquals(ScanDurationRange(30, 600), unlimited.adjustMax(-1))

        // Endpoints can meet (min == max) without crossing
        val tight = ScanDurationRange(45, 45)
        assertFalse(tight.canIncreaseMin)
        assertFalse(tight.canDecreaseMax)
        assertEquals(tight, tight.adjustMin(1))
        assertEquals(tight, tight.adjustMax(-1))

        // Min cannot drop below 0
        val atZero = ScanDurationRange(0, 10)
        assertFalse(atZero.canDecreaseMin)
        assertEquals(atZero, atZero.adjustMin(-5))
    }

    @Test
    fun sliderConversionRoundTripsFiniteAndUnlimited() {
        val finite = ScanDurationRange(42, 315)
        val finiteSlider = finite.toSliderRange()
        assertEquals(finite, ScanDurationRange.fromSlider(finiteSlider.start, finiteSlider.endInclusive))

        val unlimited = ScanDurationRange(30, null)
        val unlimitedSlider = unlimited.toSliderRange()
        assertEquals(ScanDurationRange.SLIDER_UNLIMITED.toFloat(), unlimitedSlider.endInclusive)
        assertEquals(unlimited, ScanDurationRange.fromSlider(unlimitedSlider.start, unlimitedSlider.endInclusive))
    }

    @Test
    fun presetsMatchAndDefaultIsThirtySecToTenMin() {
        assertEquals(ScanDurationRange(30, 600), ScanDurationRange.DEFAULT)
        assertEquals(ScanDurationPreset.THIRTY_SEC_TO_TEN_MIN, ScanDurationRange.DEFAULT.matchedPreset())
        assertEquals(ScanDurationPreset.ALL, ScanDurationRange(0, null).matchedPreset())
        assertEquals(ScanDurationPreset.AT_LEAST_30S, ScanDurationRange(30, null).matchedPreset())
        assertEquals(ScanDurationPreset.ONE_TO_SIX_MIN, ScanDurationRange(60, 360).matchedPreset())
        assertNull(ScanDurationRange(31, 600).matchedPreset())
    }

    @Test
    fun normalizeClampsOutOfRangeAndInvertedBounds() {
        assertEquals(ScanDurationRange(0, 600), ScanDurationRange(-10, 999).normalize())
        assertEquals(ScanDurationRange(120, 120), ScanDurationRange(120, 60).normalize())
        assertEquals(ScanDurationRange(600, null), ScanDurationRange(900, null).normalize())
    }

    @Test
    fun summarizeCountsNewAndSkippedCorrectly() {
        val candidates = listOf(
            ScannedAudioCandidate("content://audio/1", "Short", "", 15_000L),
            ScannedAudioCandidate("content://audio/2", "Song A", "Artist", 180_000L),
            ScannedAudioCandidate("content://audio/3", "Song B", "Artist", 240_000L),
            ScannedAudioCandidate("content://audio/3", "Song B Dup", "Artist", 240_000L),
            ScannedAudioCandidate("content://audio/4", "Podcast", "", 900_000L)
        )
        val existing = setOf("content://audio/2")

        val summary = summarizeScanCandidates(candidates, existing, ScanDurationRange(30, 600))
        assertEquals(3, summary.matchedCount)
        assertEquals(1, summary.newCount)
        assertEquals(2, summary.skippedCount)

        val emptySummary = summarizeScanCandidates(candidates, existing, ScanDurationRange(400, 500))
        assertEquals(0, emptySummary.matchedCount)
        assertEquals(0, emptySummary.newCount)
        assertEquals(0, emptySummary.skippedCount)
    }

    @Test
    fun formatSecondsFormatsMmSs() {
        assertEquals("00:00", ScanDurationRange.formatSeconds(0))
        assertEquals("00:30", ScanDurationRange.formatSeconds(30))
        assertEquals("01:05", ScanDurationRange.formatSeconds(65))
        assertEquals("10:00", ScanDurationRange.formatSeconds(600))
    }

    @Test
    fun edgeCasesForSubSecondDurationSliderRoundingAndHighMinUnlimitedStepDown() {
        val fromZero = ScanDurationRange(0, 0)
        assertFalse(fromZero.matches(-500L))
        assertFalse(fromZero.matches(0L))
        assertTrue(fromZero.matches(500L))
        assertFalse(fromZero.matches(1_000L))

        assertEquals(ScanDurationRange(600, 600), ScanDurationRange(600, null).adjustMax(-1))
        assertEquals(ScanDurationRange(120, 120), ScanDurationRange.fromSlider(120f, 60f))
        assertEquals(ScanDurationRange(600, null), ScanDurationRange.fromSlider(601f, 601f))
        assertEquals(ScanDurationRange(30, 600), ScanDurationRange.fromSlider(30f, 600.4f))
        assertEquals(ScanDurationRange(30, null), ScanDurationRange.fromSlider(30f, 600.5f))
    }
}
