package com.singalarm.ui

import com.singalarm.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingtoneRangeSelectionTest {
    private val source = Track("source", "Song", "未分析")
    private val clip = source.copy(uri = "clip", sourceUri = source.uri)

    @Test fun selectionAnalyzesOnlyWhenRequiredAndNeverForcesRange() {
        assertEquals(RingtoneSelection.ANALYZE, ringtoneSelection(source, requiresAnalysis = true))
        assertEquals(RingtoneSelection.SELECT, ringtoneSelection(source, requiresAnalysis = false))
        assertEquals(RingtoneSelection.SELECT, ringtoneSelection(source.copy(status = "就绪"), requiresAnalysis = true))
        assertEquals(RingtoneSelection.SELECT, ringtoneSelection(source.copy(status = "就绪"), requiresAnalysis = false))
    }

    @Test fun existingClipsSkipTheRangeEditor() {
        assertEquals(RingtoneSelection.SELECT, ringtoneSelection(clip, false))
        assertEquals(RingtoneSelection.ANALYZE, ringtoneSelection(clip, true))
        assertEquals(RingtoneSelection.SELECT, ringtoneSelection(clip.copy(status = "就绪"), true))
    }

    @Test fun cleanupAppliesOnlyToANewClipCreatedForAnalysis() {
        assertEquals(clip.uri, ephemeralAnalysisTarget(clip, analyze = true, created = true))
        assertNull(ephemeralAnalysisTarget(clip, analyze = true, created = false))
        assertNull(ephemeralAnalysisTarget(clip, analyze = false, created = true))
        assertNull(ephemeralAnalysisTarget(clip.copy(status = "就绪"), analyze = true, created = true))
        assertNull(ephemeralAnalysisTarget(source, analyze = true, created = true))
    }
}
