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
import com.singalarm.data.AlarmDao
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Add
import androidx.lifecycle.ViewModelProvider
import android.widget.Toast
import android.net.Uri
import java.io.File

internal fun groupRingtones(tracks: List<Track>, query: String): Map<Boolean, List<Track>> {
    val keyword = query.trim()
    return tracks.filter { it.name.contains(keyword, ignoreCase = true) }
        .sortedWith(compareByDescending<Track> { it.status == "就绪" }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.uri })
        .groupBy { it.status == "就绪" }
}

@Composable
internal fun RingtoneGroups(dao: AlarmDao, tracks: List<Track>, choose: (Track) -> Unit, row: @Composable (Track) -> Unit) {
    val activity = LocalActivity.current as ComponentActivity
    val vm = remember(activity) { ViewModelProvider(activity)[RingtoneImportViewModel::class.java] }
    var request by rememberSaveable(vm.instance) { mutableStateOf<String?>(null) }
    val picker = key(vm.instance) {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            vm.receive(request, activity.applicationContext, dao, uris)
        }
    }
    DisposableEffect(activity) {
        onDispose { if (!activity.isChangingConfigurations) vm.finish(request) }
    }
    val practice = remember { Uri.fromFile(File(activity.filesDir, "singalarm-practice.wav")).toString() }
    val launch = {
        vm.begin()?.let {
            request = it
            try {
                picker.launch(arrayOf("audio/*"))
            } catch (_: android.content.ActivityNotFoundException) {
                vm.finish(it)
                Toast.makeText(activity, "无法打开文件选择器", Toast.LENGTH_LONG).show()
            }
        }
        Unit
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (tracks.any { it.uri != practice }) {
            IconButton(launch, enabled = vm.request == null) { Icon(Icons.Default.Add, "导入本地歌曲") }
        } else {
            Button(launch, enabled = vm.request == null) { Text("导入本地歌曲") }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var pinned by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val state = rememberLazyListState()
    LaunchedEffect(vm.result, request) {
        val batch = vm.result ?: return@LaunchedEffect
        if (request == null || request != vm.request) return@LaunchedEffect
        vm.finish(request)
        request = null
        batch.selection?.let(choose)
        if (batch.pinned.isNotEmpty()) {
            pinned = ArrayList(batch.pinned)
            query = ""
            state.requestScrollToItem(0)
        }
        if (batch.failures.isNotEmpty()) {
            Toast.makeText(activity, "读取失败：" + batch.failures.joinToString("、"), Toast.LENGTH_LONG).show()
        }
    }
    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val top = pinned.mapNotNull(byUri::get).filter { it.name.contains(query.trim(), true) }
    val groups = remember(tracks, pinned, query) { groupRingtones(tracks.filterNot { it.uri in pinned }, query) }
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
    LazyColumn(Modifier.fillMaxWidth().imePadding(), state = state) {
        if (top.isNotEmpty()) {
            item { Text("本次导入", Modifier.padding(vertical = 12.dp)) }
            items(top, key = { it.uri }) { row(it) }
        }
        if (groups.isEmpty() && top.isEmpty()) item {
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
