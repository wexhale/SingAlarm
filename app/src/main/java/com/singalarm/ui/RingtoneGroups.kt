package com.singalarm.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.singalarm.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun creationTime(resolver: ContentResolver, uri: String): Instant? = try {
    resolver.openFileDescriptor(Uri.parse(uri), "r")?.use { descriptor ->
        val attributes = Files.readAttributes(
            Paths.get("/proc/self/fd/${descriptor.fd}"), BasicFileAttributes::class.java
        )
        // Some file systems substitute the modification time when birth time is unavailable.
        attributes.creationTime().takeIf {
            attributes.isRegularFile && it.toMillis() > 0 && it != attributes.lastModifiedTime()
        }?.toInstant()
    }
} catch (_: java.io.IOException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: UnsupportedOperationException) {
    null
}

internal fun groupRingtones(tracks: List<Track>, times: Map<String, Instant?>, zone: ZoneId) =
    tracks.sortedWith(compareByDescending<Track> { it.status == "就绪" }
        .thenByDescending { times[it.uri] }.thenBy { it.name }.thenBy { it.uri })
        .groupBy { it.status == "就绪" }
        .mapValues { (_, group) -> group.groupBy { times[it.uri]?.atZone(zone)?.toLocalDate() } }

private val dayFormat = DateTimeFormatter.ofPattern("yyyy年M月d日")

@Composable
internal fun RingtoneGroups(tracks: List<Track>, row: @Composable (Track) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val uris = remember(tracks) { tracks.map { it.uri }.toSet() }
    val times by produceState<Map<String, Instant?>>(emptyMap(), resolver, uris) {
        value = withContext(Dispatchers.IO) {
            uris.associateWith { ensureActive(); creationTime(resolver, it) }
        }
    }
    val zone = ZoneId.systemDefault()
    val groups = remember(tracks, times, zone) { groupRingtones(tracks, times, zone) }
    val theme = LocalAppTheme.current
    for ((ready, days) in groups) {
        Text(if (ready) "已分析" else "未分析", color = Color(theme.foreground),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        for ((day, songs) in days) {
            Text(day?.format(dayFormat) ?: "日期未知", Modifier.padding(vertical = 8.dp),
                color = Color(theme.muted), style = MaterialTheme.typography.labelMedium)
            for (song in songs) key(song.uri) { row(song) }
        }
    }
}
