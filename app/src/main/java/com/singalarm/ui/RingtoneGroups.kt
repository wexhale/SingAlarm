package com.singalarm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.singalarm.data.Track

internal fun groupRingtones(tracks: List<Track>, query: String): Map<Boolean, List<Track>> {
    val keyword = query.trim()
    return tracks.filter { it.name.contains(keyword, ignoreCase = true) }
        .sortedWith(compareByDescending<Track> { it.status == "就绪" }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.uri })
        .groupBy { it.status == "就绪" }
}

@Composable
internal fun RingtoneGroups(tracks: List<Track>, row: @Composable (Track) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(tracks, query) { groupRingtones(tracks, query) }
    val theme = LocalAppTheme.current
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text("搜索铃声名称") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                Icon(Icons.Default.Close, "清除搜索")
            }
        }
    )
    LazyColumn(Modifier.fillMaxWidth().imePadding()) {
        if (groups.isEmpty()) item {
            Text(if (query.isBlank()) "暂无铃声" else "未找到匹配的铃声",
                Modifier.padding(vertical = 16.dp), color = Color(theme.muted))
        }
        for ((ready, songs) in groups) {
            item {
                Text(if (ready) "已分析" else "未分析", Modifier.padding(vertical = 12.dp),
                    color = Color(theme.foreground), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
            }
            items(songs, key = { it.uri }) { row(it) }
        }
    }
}
