package com.singalarm.analysis

import com.singalarm.data.Track
import org.junit.Assert.*
import org.junit.Test

class RingtoneRangeModelTest {
    @Test fun defaultsRespectDurationBoundaries() {
        assertNull(defaultClipRange(0))
        for (duration in listOf(500L, 4999L, 5000L, 899999L, 900000L, 900001L)) {
            assertEquals(ClipRange(0, minOf(duration, 900000), duration < 5000), defaultClipRange(duration))
        }
    }

    @Test fun handlesStopAtSourceAndSpanLimits() {
        assertEquals(0, clampStart(1000, 4999, 4999))
        assertEquals(4999, clampEnd(100, 0, 4999))
        assertEquals(0, clampStart(-1, 5000, 6000))
        assertEquals(15000, clampStart(20000, 20000, 40000))
        assertEquals(100000, clampStart(0, 1000000, 1100000))
        assertEquals(6000, clampEnd(900, 1000, 20000))
        assertEquals(20000, clampEnd(900000, 1000, 20000))
        assertEquals(901000, clampEnd(1000000, 1000, 2000000))
    }

    @Test fun namesFollowHandlesUntilEditedAndBlankFallsBackOnConfirmation() {
        val before = defaultClipName("歌", 59999, 3599999)
        val after = defaultClipName("歌", 3600000, 3661999)
        assertEquals("歌•00:59-59:59", before)
        assertEquals("歌•1:00:00-1:01:01", after)
        assertEquals(before, ClipName().displayed(before))
        assertEquals(after, ClipName().displayed(after))
        assertEquals("副歌", ClipName("副歌").displayed(after))
        assertEquals("副歌", ClipName(" 副歌 ").confirmed(after))
        assertEquals("", ClipName("").displayed(after))
        assertEquals(after, ClipName("").confirmed(after))
    }

    @Test fun duplicatesMatchBothEndpointsInWholeSeconds() {
        val clip = Track("id", "歌", "未分析", sourceUri = "source", clipStartMs = 1999, clipEndMs = 7999)
        val clips = listOf(clip)
        assertEquals(clip, findDuplicateClip(clips, 1000, 7000))
        assertNull(findDuplicateClip(clips, 2000, 7000))
        assertNull(findDuplicateClip(clips, 1000, 8000))
        assertNull(findDuplicateClip(listOf(clip.copy(sourceUri = "")), 1000, 7000))
    }
}
