package com.singalarm.ui

import com.singalarm.data.Track
import kotlinx.coroutines.CancellationException

internal enum class LibraryTab { READY, PENDING }

internal fun initialLibraryTab(tracks: List<Track>): LibraryTab =
    if (tracks.any { it.status == "就绪" }) LibraryTab.READY else LibraryTab.PENDING

internal fun tabAfterImport(current: LibraryTab, addedCount: Int): LibraryTab =
    if (addedCount > 0) LibraryTab.PENDING else current

internal fun toggleTabSelectAll(selected: Set<String>, visibleUris: List<String>): Set<String> =
    if (selected.containsAll(visibleUris)) selected - visibleUris.toSet() else selected + visibleUris

internal enum class TrackMenuGroup(val label: String) {
    USE("使用"), EDIT("编辑"), DELETE("删除")
}

internal enum class TrackMenuAction(val label: String) {
    DEFAULT("设为默认"), TRIAL("试唱"), RENAME("重命名"), REANALYZE("重新分析"),
    ANALYZE("分析"), CANCEL_ANALYSIS("取消分析"), DELETE_ANALYSIS("删除已分析"), REMOVE("从列表中删除")
}

internal fun buildTrackMenuGroups(track: Track): List<Pair<TrackMenuGroup, List<TrackMenuAction>>> = buildList {
    val ready = track.status == "就绪"
    if (ready && track.isClip) {
        add(TrackMenuGroup.USE to listOf(TrackMenuAction.DEFAULT, TrackMenuAction.TRIAL))
    }
    add(TrackMenuGroup.EDIT to buildList {
        if (track.isClip) add(TrackMenuAction.RENAME)
        add(when (track.status) {
            "分析中", "等待分析" -> TrackMenuAction.CANCEL_ANALYSIS
            "就绪" -> TrackMenuAction.REANALYZE
            else -> TrackMenuAction.ANALYZE
        })
    })
    add(TrackMenuGroup.DELETE to buildList {
        if (ready) add(TrackMenuAction.DELETE_ANALYSIS)
        add(TrackMenuAction.REMOVE)
    })
}

internal fun matchingTracks(tracks: List<Track>, query: String): List<Track> {
    val term = query.trim()
    return tracks.filter { it.name.contains(term, true) || it.artist.contains(term, true) }
}

internal suspend fun deleteBatch(uris: List<String>, delete: suspend (String) -> Boolean): Set<String> =
    uris.filterNot { uri ->
        try {
            delete(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }.toSet()
