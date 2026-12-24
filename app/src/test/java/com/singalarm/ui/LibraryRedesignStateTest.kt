package com.singalarm.ui

import com.singalarm.R
import com.singalarm.data.Track
import com.singalarm.data.TrackStatus
import com.singalarm.ui.TrackMenuAction.*
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryRedesignStateTest {
    private val pending = Track("uri", "song", "未分析")

    @Test fun initialTabPrefersAnyReadyTrack() {
        assertEquals(LibraryTab.PENDING, initialLibraryTab(emptyList()))
        assertEquals(LibraryTab.PENDING, initialLibraryTab(listOf(pending)))
        assertEquals(LibraryTab.READY, initialLibraryTab(listOf(pending, pending.copy(status = "就绪"))))
    }

    @Test fun onlyNewImportsSwitchToPending() {
        for (tab in LibraryTab.values()) {
            assertEquals(tab, tabAfterImport(tab, 0))
            assertEquals(tab, tabAfterImport(tab, -1))
            assertEquals(LibraryTab.PENDING, tabAfterImport(tab, 1))
        }
    }

    @Test fun selectAllTogglesOnlyVisibleTracks() {
        val selected = setOf("hidden", "first")
        val visible = listOf("first", "second")
        assertEquals(selected, toggleTabSelectAll(selected, emptyList()))
        assertEquals(visible.toSet(), toggleTabSelectAll(emptySet(), visible))
        val all = toggleTabSelectAll(selected, visible)
        assertEquals(setOf("hidden", "first", "second"), all)
        assertEquals(setOf("hidden"), toggleTabSelectAll(all, visible))
    }

    @Test fun readyMenusIncludeUseAndRenameForAllTracks() {
        val track = pending.copy(status = "就绪")
        val delete = TrackMenuGroup.DELETE to listOf(DELETE_ANALYSIS, REMOVE)
        val expected = listOf(
            TrackMenuGroup.USE to listOf(DEFAULT, TRIAL),
            TrackMenuGroup.EDIT to listOf(RENAME, CUT, REANALYZE),
            delete
        )
        assertEquals(expected, buildTrackMenuGroups(track))
        assertEquals(expected, buildTrackMenuGroups(track.copy(sourceUri = "source")))
    }

    @Test fun pendingMenusMatchAnalysisStateForAllTracks() {
        for ((status, action) in listOf("未分析" to ANALYZE, "分析失败" to ANALYZE,
            "等待分析" to CANCEL_ANALYSIS, "分析中" to CANCEL_ANALYSIS)) {
            val track = pending.copy(status = status)
            val use = TrackMenuGroup.USE to listOf(DEFAULT)
            val delete = TrackMenuGroup.DELETE to listOf(REMOVE)
            val expected = listOf(use, TrackMenuGroup.EDIT to listOf(RENAME, CUT, action), delete)
            assertEquals(status, expected, buildTrackMenuGroups(track))
            assertEquals(status, expected, buildTrackMenuGroups(track.copy(sourceUri = "source")))
        }
    }

    @Test fun defaultMenuActionLabelDistinguishesReadyAndUnanalyzedTracks() {
        assertEquals(R.string.track_action_default, trackMenuActionLabelRes(DEFAULT, pending.copy(status = TrackStatus.READY)))
        for (status in listOf(TrackStatus.UNANALYZED, TrackStatus.FAILED, TrackStatus.QUEUED, TrackStatus.ANALYZING, "未分析", "分析失败")) {
            assertEquals(R.string.track_action_analyze_default, trackMenuActionLabelRes(DEFAULT, pending.copy(status = status)))
        }
        assertEquals(R.string.track_action_rename, trackMenuActionLabelRes(RENAME, pending))
    }

    @Test fun reconcileDefaultRingUriClearsUnanalyzedOrMissingTracks() {
        val tracks = listOf(
            Track("ready", "Ready", "就绪"),
            Track("pending", "Pending", "未分析"),
            Track("failed", "Failed", "分析失败")
        )
        assertEquals("", reconcileDefaultRingUri("", tracks))
        assertEquals("ready", reconcileDefaultRingUri("ready", tracks))
        assertEquals("", reconcileDefaultRingUri("pending", tracks))
        assertEquals("", reconcileDefaultRingUri("failed", tracks))
        assertEquals("", reconcileDefaultRingUri("missing", tracks))
    }
}
