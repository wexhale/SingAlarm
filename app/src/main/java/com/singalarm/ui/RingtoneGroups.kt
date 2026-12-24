package com.singalarm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.ViewModelProvider
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import com.singalarm.R
import com.singalarm.data.TrackStatus

internal fun groupRingtones(tracks: List<Track>, query: String): Map<Boolean, List<Track>> {
    val keyword = query.trim()
    return tracks.filter { it.name.contains(keyword, ignoreCase = true) }
        .sortedWith(compareByDescending<Track> { TrackStatus.isReady(it.status) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.uri })
        .groupBy { TrackStatus.isReady(it.status) }
}

@Composable
internal fun RingtoneGroups(dao: AlarmDao, tracks: List<Track>, choose: (Track) -> Unit, row: @Composable (Track) -> Unit) {
    val activity = LocalActivity.current as ComponentActivity
    val vm = remember(activity) { ViewModelProvider(activity)[RingtoneImportViewModel::class.java] }
    var request by rememberSaveable(vm.instance) { mutableStateOf<String?>(null) }
    val picker = key(vm.instance) {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            vm.receive(request, com.singalarm.system.AppLanguage.wrapContext(activity.applicationContext), dao, uris)
        }
    }
    DisposableEffect(activity) {
        onDispose { if (!activity.isChangingConfigurations) vm.finish(request) }
    }
    val theme = LocalAppTheme.current
    val launch = {
        vm.begin()?.let {
            request = it
            try {
                picker.launch(arrayOf("audio/*"))
            } catch (_: android.content.ActivityNotFoundException) {
                vm.finish(it)
                Toast.makeText(activity, activity.getString(R.string.ringtone_groups_picker_failed), Toast.LENGTH_LONG).show()
            }
        }
        Unit
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.ringtone_groups_title), color = Color(theme.foreground), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        SmoothFilledIconButton(onClick = launch, enabled = vm.request == null, shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ProtoAccent,
                contentColor = Color(theme.background), disabledContainerColor = ProtoAccent.copy(alpha = 0.38f))) {
            Icon(SingAlarmIcons.Add, stringResource(R.string.library_import_audio))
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
            val sep = activity.getString(R.string.list_separator)
            Toast.makeText(activity, activity.getString(R.string.ringtone_groups_read_failed, batch.failures.joinToString(sep)), Toast.LENGTH_LONG).show()
        }
    }
    val byUri = remember(tracks) { tracks.associateBy { it.uri } }
    val top = pinned.mapNotNull(byUri::get).filter { it.name.contains(query.trim(), true) }
    val groups = remember(tracks, pinned, query) { groupRingtones(tracks.filterNot { it.uri in pinned }, query) }
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth().background(Color(theme.foreground).copy(alpha = 8 / 255f), shape)
            .border(1.dp, Color(theme.border), shape).padding(horizontal = 12.dp),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color(theme.foreground)),
        cursorBrush = SolidColor(ProtoAccent),
        decorationBox = { inner ->
            Row(Modifier.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(SingAlarmIcons.Search, null, Modifier.size(26.dp), tint = NormalIconTint)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(R.string.ringtone_groups_search_placeholder), color = Color(theme.muted))
                    inner()
                }
                if (query.isNotEmpty()) SmoothIconButton(onClick = { query = "" }) {
                    Icon(SingAlarmIcons.Clear, stringResource(R.string.library_search_clear_cd), tint = NormalIconTint)
                }
            }
        }
    )
    Spacer(Modifier.height(6.dp))
    LazyColumn(Modifier.fillMaxWidth().imePadding(), state = state) {
        if (top.isNotEmpty()) {
            item { Text(stringResource(R.string.ringtone_groups_imported), Modifier.padding(vertical = 12.dp)) }
            items(top, key = { it.uri }) { row(it) }
        }
        if (groups.isEmpty() && top.isEmpty()) item {
            Text(stringResource(if (query.isBlank()) R.string.ringtone_groups_empty else R.string.ringtone_groups_no_match),
                Modifier.padding(vertical = 16.dp), color = Color(theme.muted))
        }
        for ((ready, songs) in groups) {
            item {
                Text(stringResource(if (ready) R.string.ringtone_groups_analyzed else R.string.ringtone_groups_unanalyzed), Modifier.padding(vertical = 12.dp),
                    color = Color(theme.foreground), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
            }
            items(songs, key = { it.uri }) { row(it) }
        }
    }
}
