package com.singalarm.ui

import com.singalarm.data.Track
import kotlinx.coroutines.CancellationException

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
