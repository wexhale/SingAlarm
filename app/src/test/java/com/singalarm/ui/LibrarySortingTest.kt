package com.singalarm.ui

import com.singalarm.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySortingTest {
    @Test fun pinyinInitialHandlesLatinChineseAndSymbols() {
        assertEquals("A", pinyinInitial("apple"))
        assertEquals("Z", pinyinInitial("Zebra"))
        assertEquals("A", pinyinInitial("爱如潮水"))
        assertEquals("B", pinyinInitial("北京欢迎你"))
        assertEquals("C", pinyinInitial("晨光"))
        assertEquals("Y", pinyinInitial("夜风"))
        assertEquals("Z", pinyinInitial("追光者"))
        assertEquals("#", pinyinInitial("123数字歌"))
        assertEquals("#", pinyinInitial("  "))
    }

    @Test fun groupTracksByPinyinSortsAToZWithReadyBeforePendingInsideEachSection() {
        val tracks = listOf(
            Track("u1", "100分", "未分析"),
            Track("u2", "晨光未分析", "未分析"),
            Track("u3", "晨光已分析", "就绪"),
            Track("u4", "alpha", "未分析"),
            Track("u5", "Beta", "就绪"),
            Track("u6", "爱在西元前", "就绪"),
            Track("u7", "2026已分析", "就绪")
        )
        val sections = groupTracksByPinyin(tracks)
        assertEquals(listOf("A", "B", "C", "#"), sections.map { it.letter })
        assertEquals(listOf("u6", "u4"), sections[0].tracks.map { it.uri })
        assertEquals(listOf("u5"), sections[1].tracks.map { it.uri })
        assertEquals(listOf("u3", "u2"), sections[2].tracks.map { it.uri })
        assertEquals(listOf("u7", "u1"), sections[3].tracks.map { it.uri })
    }

    @Test fun orderLibraryTracksPinsDefaultOnceAndShiftsSectionPositions() {
        val tracks = listOf(
            Track("u1", "Alpha", "就绪"),
            Track("u2", "Beta", "就绪"),
            Track("u3", "晨光", "就绪"),
            Track("u4", "追光者", "未分析")
        )
        val ordered = orderLibraryTracks(tracks, defaultUri = "u3")
        assertEquals("u3", ordered.pinnedDefault?.uri)
        assertEquals(listOf("u3", "u1", "u2", "u4"), ordered.visible.map { it.uri })
        assertEquals(listOf("A", "B", "Z"), ordered.sections.map { it.letter })
        assertEquals(mapOf("A" to 1, "B" to 2, "Z" to 3), ordered.sectionPositions)
        assertNull(scrolledIndexLetter(ordered, 0))
        assertEquals("A", scrolledIndexLetter(ordered, 1))
        assertEquals("Z", scrolledIndexLetter(ordered, 3))
    }

    @Test fun orderLibraryTracksSkipsPinWhenDefaultNotInFilteredMatches() {
        val tracks = listOf(
            Track("u1", "Alpha", "就绪"),
            Track("u2", "Beta", "就绪")
        )
        val ordered = orderLibraryTracks(tracks, defaultUri = "u3")
        assertNull(ordered.pinnedDefault)
        assertEquals(listOf("u1", "u2"), ordered.visible.map { it.uri })
        assertEquals(mapOf("A" to 0, "B" to 1), ordered.sectionPositions)
        assertEquals("A", scrolledIndexLetter(ordered, 0))
    }

    @Test fun initialLibraryScrollTargetOnlyResolvesInSelectionModeForNonFirstTrack() {
        val visible = listOf(
            Track("default", "默认歌", "就绪"),
            Track("a", "Alpha", "就绪"),
            Track("z", "Zebra", "就绪")
        )
        assertNull(initialLibraryScrollTargetIndex(visible, selectionMode = false, selectedUri = "z"))
        assertNull(initialLibraryScrollTargetIndex(visible, selectionMode = true, selectedUri = "default"))
        assertNull(initialLibraryScrollTargetIndex(visible, selectionMode = true, selectedUri = ""))
        assertNull(initialLibraryScrollTargetIndex(visible, selectionMode = true, selectedUri = "missing"))
        assertEquals(2, initialLibraryScrollTargetIndex(visible, selectionMode = true, selectedUri = "z"))
    }

    @Test fun shouldHighlightTrackSelectionOnlyInSelectionModeWhenNotPicking() {
        assertTrue(shouldHighlightTrackSelection(selectionMode = true, picking = false, trackUri = "u1", selectedUri = "u1"))
        assertFalse(shouldHighlightTrackSelection(selectionMode = true, picking = false, trackUri = "u2", selectedUri = "u1"))
        assertFalse(shouldHighlightTrackSelection(selectionMode = true, picking = true, trackUri = "u1", selectedUri = "u1"))
        assertFalse(shouldHighlightTrackSelection(selectionMode = false, picking = false, trackUri = "u1", selectedUri = "u1"))
        assertFalse(shouldHighlightTrackSelection(selectionMode = true, picking = false, trackUri = "", selectedUri = ""))
    }

    @Test fun softSelectSoundSynthesizesNonEmptyPcmAndWav() {
        val pcm = synthesizeSoftSelectPcm()
        assertEquals(44100 * 36 / 1000, pcm.size)
        val wav = buildMonoPcm16Wav(pcm)
        assertEquals(44 + pcm.size * 2, wav.size)
    }
}
