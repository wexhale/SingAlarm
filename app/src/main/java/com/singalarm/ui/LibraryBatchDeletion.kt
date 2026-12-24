package com.singalarm.ui

import androidx.annotation.StringRes
import com.singalarm.R
import com.singalarm.data.BuiltinRingtones
import com.singalarm.data.Track
import com.singalarm.data.TrackStatus
import kotlinx.coroutines.CancellationException

internal fun isDeletableTrack(track: Track): Boolean = !BuiltinRingtones.isBuiltinUri(track.uri)

internal enum class LibraryTab { READY, PENDING }

internal fun initialLibraryTab(tracks: List<Track>): LibraryTab =
    if (tracks.any { TrackStatus.isReady(it.status) }) LibraryTab.READY else LibraryTab.PENDING

internal fun tabAfterImport(current: LibraryTab, addedCount: Int): LibraryTab =
    if (addedCount > 0) LibraryTab.PENDING else current

internal fun toggleTabSelectAll(selected: Set<String>, visibleUris: List<String>): Set<String> =
    if (selected.containsAll(visibleUris)) selected - visibleUris.toSet() else selected + visibleUris

internal enum class TrackMenuGroup(@StringRes val labelRes: Int) {
    USE(R.string.track_group_use),
    EDIT(R.string.track_group_edit),
    DELETE(R.string.track_group_delete)
}

internal enum class TrackMenuAction(@StringRes val labelRes: Int) {
    DEFAULT(R.string.track_action_default),
    TRIAL(R.string.track_action_trial),
    RENAME(R.string.track_action_rename),
    CUT(R.string.track_action_cut),
    REANALYZE(R.string.track_action_reanalyze),
    ANALYZE(R.string.track_action_analyze),
    CANCEL_ANALYSIS(R.string.track_action_cancel_analysis),
    DELETE_ANALYSIS(R.string.track_action_delete_analysis),
    REMOVE(R.string.track_action_remove)
}

@StringRes
internal fun trackMenuActionLabelRes(action: TrackMenuAction, track: Track): Int =
    if (action == TrackMenuAction.DEFAULT && !TrackStatus.isReady(track.status)) R.string.track_action_analyze_default
    else action.labelRes

internal fun buildTrackMenuGroups(track: Track): List<Pair<TrackMenuGroup, List<TrackMenuAction>>> = buildList {
    if (BuiltinRingtones.isBuiltinUri(track.uri)) {
        add(TrackMenuGroup.USE to listOf(TrackMenuAction.DEFAULT, TrackMenuAction.TRIAL))
        return@buildList
    }
    val ready = TrackStatus.isReady(track.status)
    add(TrackMenuGroup.USE to buildList {
        add(TrackMenuAction.DEFAULT)
        if (ready) add(TrackMenuAction.TRIAL)
    })
    add(TrackMenuGroup.EDIT to buildList {
        add(TrackMenuAction.RENAME)
        add(TrackMenuAction.CUT)
        add(when (TrackStatus.normalize(track.status)) {
            TrackStatus.ANALYZING, TrackStatus.QUEUED -> TrackMenuAction.CANCEL_ANALYSIS
            TrackStatus.READY -> TrackMenuAction.REANALYZE
            else -> TrackMenuAction.ANALYZE
        })
    })
    add(TrackMenuGroup.DELETE to buildList {
        if (ready) add(TrackMenuAction.DELETE_ANALYSIS)
        add(TrackMenuAction.REMOVE)
    })
}

internal fun matchingTracks(
    tracks: List<Track>,
    query: String,
    nameOf: (Track) -> String = { it.name },
    artistOf: (Track) -> String = { it.artist }
): List<Track> {
    val term = query.trim()
    return tracks.filter { nameOf(it).contains(term, true) || artistOf(it).contains(term, true) }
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
