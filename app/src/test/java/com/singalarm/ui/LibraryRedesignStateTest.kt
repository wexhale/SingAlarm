package com.singalarm.ui

import com.singalarm.data.Track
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

    @Test fun readyMenusKeepUseAndRenameExclusiveToClips() {
        val track = pending.copy(status = "就绪")
        val delete = TrackMenuGroup.DELETE to listOf(DELETE_ANALYSIS, REMOVE)
        assertEquals(listOf(TrackMenuGroup.EDIT to listOf(REANALYZE), delete), buildTrackMenuGroups(track))
        assertEquals(
            listOf(TrackMenuGroup.USE to listOf(DEFAULT, TRIAL),
                TrackMenuGroup.EDIT to listOf(RENAME, REANALYZE), delete),
            buildTrackMenuGroups(track.copy(sourceUri = "source"))
        )
    }

    @Test fun pendingMenusMatchAnalysisStateForSourcesAndClips() {
        for ((status, action) in listOf("未分析" to ANALYZE, "分析失败" to ANALYZE,
            "等待分析" to CANCEL_ANALYSIS, "分析中" to CANCEL_ANALYSIS)) {
            val track = pending.copy(status = status)
            val delete = TrackMenuGroup.DELETE to listOf(REMOVE)
            assertEquals(status, listOf(TrackMenuGroup.EDIT to listOf(action), delete), buildTrackMenuGroups(track))
            assertEquals(status, listOf(TrackMenuGroup.EDIT to listOf(RENAME, action), delete),
                buildTrackMenuGroups(track.copy(sourceUri = "source")))
        }
    }
}
