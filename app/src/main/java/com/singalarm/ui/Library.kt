package com.singalarm.ui

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.room.withTransaction
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.analysis.TrackAnalysis
import com.singalarm.analysis.RingtoneAnalysisCoordinator
import com.singalarm.system.RingSessionBus
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import com.singalarm.data.*
import com.singalarm.system.AlarmScheduler
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.singalarm.system.RingActivity

/** 读取本地音频的歌手与时长；读不到时返回空值，界面回退为「—:—」。 */
internal fun readAudioMetadata(context: Context, uri: Uri): Pair<String, Long> {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        artist to duration
    } catch (_: Exception) {
        "" to 0L
    } finally {
        retriever.release()
    }
}

internal fun audioDuration(context: Context, uri: Uri?): Long {
    if (uri == null) return 0L
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        retriever.release()
    }
}

/** 文件选择器与媒体库共用的展示名：优先文件名，去掉扩展名。 */
private fun displayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        ?: "音频"

// Compatibility entry point for the editor until its K03 draft lifecycle is connected.
internal object AnalysisJobs {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    fun start(ctx: Context, dao: AlarmDao, track: Track) {
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            RingtoneAnalysisCoordinator.get(ctx).startLibrary(track.uri)
        }
    }

    private const val OWNED = "pendingLibraryClips"

    private fun owned(ctx: Context) = Prefs.shared(ctx).getStringSet(OWNED, emptySet()).orEmpty()

    @Synchronized
    private fun ownership(ctx: Context, uri: String, pending: Boolean) {
        val current = owned(ctx)
        Prefs.shared(ctx).edit().putStringSet(OWNED, if (pending) current + uri else current - uri).apply()
    }

    fun owns(ctx: Context, uri: String) = uri in owned(ctx)

    fun startNewClip(ctx: Context, dao: AlarmDao, track: Track) {
        val app = ctx.applicationContext
        val coordinator = RingtoneAnalysisCoordinator.get(app)
        ownership(app, track.uri, true)
        scope.launch {
            try {
                coordinator.startLibrary(track.uri)
                val terminal = dao.tracks().map { rows -> rows.find { it.uri == track.uri } }
                    .first { it == null || it.status == "就绪" || it.status == "分析失败" }
                if (terminal?.status != "分析失败") ownership(app, track.uri, false)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                coordinator.discardNewClip(track.uri)
                ownership(app, track.uri, false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "无法分析《" + track.name + "》", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    suspend fun cancel(ctx: Context, coordinator: RingtoneAnalysisCoordinator, uri: String) {
        if (owns(ctx, uri)) {
            coordinator.discardNewClip(uri)
            ownership(ctx, uri, false)
        } else coordinator.cancelLibrary(uri)
    }

    fun finishReady(ctx: Context, tracks: List<Track>) {
        tracks.filter { it.status == "就绪" && owns(ctx, it.uri) }.forEach { ownership(ctx, it.uri, false) }
    }
}

private val imports = MutableStateFlow(0)

@Composable
internal fun LibraryImportButton(dao: AlarmDao) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val item = importDocuments(ctx, dao, listOf(uri)).items.single()
            if (item.added) imports.value++
            else if (item.track == null) Toast.makeText(ctx, "读取失败：" + item.name, Toast.LENGTH_LONG).show()
            else Toast.makeText(ctx, "该音频已在铃声库中", Toast.LENGTH_LONG).show()
        }
    }
    IconButton({ picker.launch(arrayOf("audio/*")) }) { Icon(Icons.Default.FileUpload, "导入音频", tint = ProtoAccent) }
}

internal fun libraryHeaderCountText(picking: Boolean, matches: Int, selected: Int) =
    if (picking) "已选 ${selected} 首" else "共 ${matches} 首"

/** 保存扫描到的音频，同一 URI 只入库一次。 */
private suspend fun importTrack(
    ctx: Context,
    dao: AlarmDao,
    existing: MutableSet<String>,
    uri: Uri,
    knownName: String? = null,
    knownArtist: String? = null,
    knownDuration: Long = 0L
): Boolean = ScheduleCoordinator.serial {
    LibraryDeletion(ctx).replay()
    val uriText = uri.toString()
    val name = knownName?.takeIf { it.isNotBlank() } ?: displayName(ctx, uri)
    if (uriText in existing) return@serial false
    val metadata = if (knownDuration > 0 && !knownArtist.isNullOrBlank()) {
        (knownArtist to knownDuration)
    } else {
        readAudioMetadata(ctx, uri)
    }
    val rowId = dao.addTrack(
        Track(
            uriText, name, "未分析",
            artist = knownArtist?.takeIf { it.isNotBlank() } ?: metadata.first,
            durationMs = if (knownDuration > 0) knownDuration else metadata.second
        )
    )
    if (rowId != -1L) {
        existing += uriText
        true
    } else false
}

/** 扫描全机音频并批量导入未分析列表，返回（新增数，跳过数）。 */
private suspend fun scanDeviceAudio(ctx: Context, dao: AlarmDao, tracks: List<Track>): Pair<Int, Int> =
    withContext(Dispatchers.IO) {
        var added = 0
        var skipped = 0
        val existing = tracks.map { it.uri }.toMutableSet()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection,
                "${MediaStore.Audio.Media.DURATION}>0", null, null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn)
                    )
                    val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(nameColumn)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                        ?: "音频"
                    val artist = cursor.getString(artistColumn)
                        ?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    val duration = cursor.getLong(durationColumn)
                    if (importTrack(ctx, dao, existing, uri, title, artist, duration)) added++ else skipped++
                }
            }
        }
        added to skipped
    }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Library(
    dao: AlarmDao,
    tracks: List<Track>,
    defaultUri: String,
    defaultChanged: (String) -> Unit
) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var query by rememberSaveable { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf("") }
    var elapsed by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<Track?>(null) }
    var rangeSource by remember { mutableStateOf<Track?>(null) }
    var renaming by remember { mutableStateOf<Track?>(null) }
    var importing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { imports.collect { query = "" } }
    val progress by TrackAnalysis.progress.collectAsState()
    val coordinator = remember(ctx) { RingtoneAnalysisCoordinator.get(ctx) }
    LaunchedEffect(tracks) { AnalysisJobs.finishReady(ctx, tracks) }
    tracks.firstOrNull { it.status == "分析失败" && AnalysisJobs.owns(ctx, it.uri) }?.let { failed ->
        RingtoneAnalysisDialog(AnalysisPanel.FAILED, failed.name, false, null, failed.detail, {},
            start = { AnalysisJobs.startNewClip(ctx, dao, failed) },
            cancel = { scope.launch { AnalysisJobs.cancel(ctx, coordinator, failed.uri) } },
            use = {}, handoff = {})
    }

    val audio = remember(ctx) { ctx.getSystemService(AudioManager::class.java) }
    var focus by remember { mutableStateOf<AudioFocusRequest?>(null) }
    fun stop() {
        val previous = player
        player = null
        playing = ""
        elapsed = 0
        previous?.release()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }
    LaunchedEffect(Unit) { RingSessionBus.activeSession.collect { if (it != null) stop() } }
    fun play(track:Track){
        val same=playing==track.uri
        stop()
        if(same || RingSessionBus.activeSession.value != null)return
        runCatching {
            val p=MediaPlayer()
            player=p
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            p.setAudioAttributes(attributes)
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { change -> if (change < 0 && player === p) stop() }
                .build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                stop()
                return
            }
            focus = request
            p.setDataSource(ctx,Uri.parse(track.uri))
            p.setOnCompletionListener{ if(player===it) stop() }
            p.setOnErrorListener{failed,_,_->
                if(player===failed) {stop();Toast.makeText(ctx,"无法播放，请重新导入",Toast.LENGTH_LONG).show()}
                true
            }
            p.setOnPreparedListener{if(player===it) { if (RingSessionBus.activeSession.value == null) it.start() else stop() }}
            playing=track.uri;p.prepareAsync()
        }.onFailure{stop();Toast.makeText(ctx,"无法播放，请重新导入",Toast.LENGTH_LONG).show()}
    }

    fun startAnalysis(track: Track) {
        if (track.status == "分析中" || track.status == "等待分析") return
        if (!track.isClip && track.status != "就绪") {
            stop()
            rangeSource = track
        } else scope.launch { coordinator.startLibrary(track.uri, replace = track.status == "就绪") }
    }

    rangeSource?.let { source ->
        RingtoneRangeSheet(source, dao, clipOnlyAllowed = false, dismiss = { rangeSource = null }) { clip, analyze, created ->
            rangeSource = null
            if (!created) query = clip.name
            if (analyze && clip.status != "就绪") {
                if (created) AnalysisJobs.startNewClip(ctx, dao, clip)
                else scope.launch { coordinator.startLibrary(clip.uri) }
            }
        }
    }

    val deletion = remember(ctx) { LibraryDeletion(ctx) }
    var picking by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf(false) }
    fun toggle(uri: String) {
        if (!deleting) selected = if (uri in selected) selected - uri else selected + uri
    }
    var confirmation by remember { mutableStateOf<Triple<List<Track>, Boolean, List<DeletionImpact>>?>(null) }
    fun previewBatch(batch: List<Track>, remove: Boolean) {
        if (deleting || batch.isEmpty()) return
        deleting = true
        scope.launch {
            try {
                val affected = ScheduleCoordinator.serial { batch.flatMap { deletion.affected(it.uri) } }
                confirmation = Triple(batch, remove, affected)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(ctx, "无法读取关联闹钟，请重试", Toast.LENGTH_LONG).show()
            } finally {
                deleting = false
            }
        }
    }
    fun previewDeletion(track: Track, remove: Boolean) = previewBatch(listOf(track), remove)
    confirmation?.let { (batch, remove, impacts) ->
        val session by RingSessionBus.activeSession.collectAsState()
        val ringingId = session?.takeIf { active -> active.singing && !active.isCompleted && batch.any { it.uri == active.ringUri } }?.alarmId
        val visible = impacts.filter { it.willClose || it.cancelNap || it.alarm.id == ringingId }
        val action = if (visible.any { it.willClose }) "删除并关闭闹钟" else "删除"
        val title = if (remove) "从铃声库移除 ${batch.size} 首歌曲？" else "删除「${batch.single().name}」的分析？"
        SingAlarmDialog(title, listOf(DialogAction("取消") { confirmation = null }, DialogAction(action) {
            confirmation = null
            deleting = true
            scope.launch {
                try {
                    val failed = deleteBatch(batch.map { it.uri }) { uri ->
                        val track = batch.first { it.uri == uri }
                        val shown = visible.filter { it.alarm.ringUri == uri }.map { it.alarm.id }.toSet()
                        val refreshed = coordinator.deleteLibrary(uri) {
                            ScheduleCoordinator.serial { deletion.confirm(uri, remove, shown) }
                        }
                        if (refreshed != null) {
                            if (!picking) confirmation = Triple(batch, remove, refreshed)
                            return@deleteBatch false
                        }
                        if (playing == track.uri) stop()
                        if (remove && defaultUri == track.uri) defaultChanged("")
                        true
                    }
                    if (picking) {
                        selected = failed
                        picking = failed.isNotEmpty()
                    }
                    if (confirmation == null) {
                        val result = "已删除 ${batch.size - failed.size} 首" +
                            if (failed.isEmpty()) "" else "，${failed.size} 首未删除，可重试"
                        Toast.makeText(ctx, result, Toast.LENGTH_LONG).show()
                    }
                } finally {
                    deleting = false
                }
            }
        }), body = {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)) {
                if (remove) Text("手机中的原始音频会保留。")
                Text("将关闭 ${visible.count { it.willClose }} 个跟唱闹钟")
                visible.forEach { impact ->
                    val alarm = impact.alarm
                    val details = listOf(alarm.timeText(), alarm.label, alarm.ruleText())
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    val effects = buildList {
                        if (impact.willClose) add("将关闭")
                        if (impact.cancelNap) add("将取消稍后再响")
                        if (alarm.id == ringingId) add("本次继续响")
                    }
                    Text("$details\n${effects.joinToString("，")}", Modifier.padding(bottom = 12.dp),
                        color = Color(LocalAppTheme.current.foreground))
                }
            }
        }) { confirmation = null }
    }

    val multiplePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            importing = true
            try {
                val batch = importDocuments(ctx, dao, uris)
                val added = batch.items.count { it.added }
                if (added > 0) imports.value++
                val message = buildString {
                    append("已导入 $added 首")
                    val skipped = batch.items.count { it.track != null && !it.added }
                    if (skipped > 0) append("，跳过 $skipped 首重复")
                    if (batch.failures.isNotEmpty()) append("，读取失败：" + batch.failures.joinToString("、"))
                }
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            } finally {
                importing = false
            }
        }
    }

    suspend fun importDeviceAudio() {
        importing = true
        try {
            val (added, skipped) = scanDeviceAudio(ctx, dao, tracks)
            if (added > 0) imports.value++
            val message = "已导入 $added 首" + if (skipped > 0) "，跳过 $skipped 首重复" else ""
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(ctx, "读取本机音频失败，请改用文件选择器", Toast.LENGTH_LONG).show()
        } finally {
            importing = false
        }
    }

    val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { importDeviceAudio() }
        else {
            Toast.makeText(ctx, "未获得音频读取权限，请选择要导入的文件", Toast.LENGTH_LONG).show()
            multiplePicker.launch(arrayOf("audio/*"))
        }
    }

    fun oneClickImport() {
        if (importing) return
        if (ctx.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED) {
            scope.launch { importDeviceAudio() }
        } else {
            permissionRequest.launch(audioPermission)
        }
    }

    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); stop() }
    }
    LaunchedEffect(playing) {
        while (playing.isNotEmpty()) {
            elapsed = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0); delay(500)
        }
    }

    val muted = Color(theme.muted)
    val shape = RoundedCornerShape(10.dp)
    val matches = matchingTracks(tracks, query)
    val ready = matches.filter { it.status == "就绪" }
    val pending = matches.filter { it.status != "就绪" }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(libraryHeaderCountText(picking, matches.size, selected.size),
                color = if (picking) Color(theme.foreground) else muted, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (picking) TextButton({ selected = matches.map { it.uri }.toSet() }, enabled = !deleting && matches.isNotEmpty()) {
                    Text(if (query.isNotBlank()) "全选搜索结果" else "全选")
                }
                OutlinedButton(onClick = { picking = !picking; selected = emptySet() }, enabled = !deleting,
                    shape = CircleShape, border = BorderStroke(1.dp, ProtoAccent.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = ProtoAccent.copy(alpha = 0.10f), contentColor = ProtoAccent),
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    if (!picking) {
                        Icon(Icons.Default.FormatListBulleted, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (picking) "取消" else "管理")
                }
            }
        }
        BasicTextField(
            query, { value ->
                query = value
                selected = selected.intersect(matchingTracks(tracks, value).map { it.uri }.toSet())
            },
            Modifier.fillMaxWidth()
                .background(Color(theme.foreground).copy(alpha = 8 / 255f), shape)
                .border(1.dp, Color(theme.border), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            enabled = !deleting,
            singleLine = true,
            textStyle = TextStyle(color = Color(theme.foreground), fontSize = 16.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(theme.accent)),
            decorationBox = { inner ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("输入关键词", color = Color(theme.muted), fontSize = 16.sp)
                        inner()
                    }
                    Icon(Icons.Default.Search, "搜索歌曲或歌手", Modifier.size(20.dp), tint = muted)
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        if (!picking) Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(Color(theme.foreground).copy(alpha = 13 / 255f), shape)
                .border(1.dp, Color(theme.border), shape)
                .clickable(enabled = !importing) { oneClickImport() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.FileUpload, null, Modifier.size(20.dp), tint = muted)
            Text("一键导入本地音频", Modifier.weight(1f), color = Color(theme.foreground), fontSize = 15.sp)
            if (importing) CircularProgressIndicator(Modifier.size(18.dp), color = ProtoAccent, strokeWidth = 2.dp)
            else Text("导入", color = ProtoAccent, fontSize = 14.sp)
        }
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val viewport = maxHeight
            val density = LocalDensity.current
            var used by remember { mutableStateOf(0.dp) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.onSizeChanged { used = with(density) { it.height.toDp() } }) {
                    Text(
                        "已分析", Modifier.padding(top = 14.dp, bottom = 8.dp),
                        color = Color(theme.foreground), fontSize = 16.sp, fontWeight = FontWeight.Bold
                    )
                    ready.forEach { track ->
                        val active = playing == track.uri
                        val card = RoundedCornerShape(16.dp)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 74.dp).clip(card)
                                .background(
                                    Brush.linearGradient(
                                        if (active) listOf(Color(theme.accent).copy(alpha = 25 / 255f), Color(theme.muted).copy(alpha = 18 / 255f))
                                        else listOf(Color(theme.foreground).copy(alpha = 13 / 255f), Color(theme.muted).copy(alpha = 9 / 255f))
                                    )
                                )
                                .border(1.dp, if (active) Color(theme.accent).copy(alpha = 85 / 255f) else Color(theme.border).copy(alpha = 34 / 255f), card)
                                .combinedClickable(
                                    onClick = { if (picking) toggle(track.uri) else play(track) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (picking) toggle(track.uri) else menu = track
                                    },
                                    onLongClickLabel = "歌曲管理"
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LibrarySpectrum(track.name, active)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(
                                    track.name, fontSize = 16.sp, color = Color(theme.foreground),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    track.artist.ifBlank { "本地音频" } + " · " + formatDuration(track.durationMs),
                                    fontSize = 12.sp, color = muted
                                )
                            }
                            if (picking) Checkbox(track.uri in selected, null) else IconButton({ play(track) }) {
                                Icon(
                                    if (active) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    (if (active) "暂停" else "试听") + track.name,
                                    tint = Color(theme.accent)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Text(
                        "未分析", Modifier.padding(top = 8.dp, bottom = 8.dp),
                        color = Color(theme.foreground), fontSize = 16.sp, fontWeight = FontWeight.Bold
                    )
                    pending.forEach { track ->
                        val busy = track.status == "分析中" || track.status == "等待分析"
                        val card = RoundedCornerShape(16.dp)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 74.dp).clip(card)
                                .background(Brush.linearGradient(listOf(Color(theme.foreground).copy(alpha = 13 / 255f), Color(theme.muted).copy(alpha = 9 / 255f))))
                                .border(1.dp, Color(theme.border).copy(alpha = 34 / 255f), card)
                                .combinedClickable(
                                    onClick = { if (picking) toggle(track.uri) else startAnalysis(track) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (picking) toggle(track.uri) else menu = track
                                    },
                                    onLongClickLabel = "歌曲管理"
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LibrarySpectrum(track.name, false)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(
                                    track.name, fontSize = 16.sp, color = Color(theme.foreground),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(track.artist.ifBlank { "本地音频" } + " · " + formatDuration(track.durationMs), fontSize = 12.sp, color = muted)
                                if (busy) {
                                    val percent = progress[track.uri]
                                    Text(
                                        if (percent != null) "分析进度 $percent%" else "正在分析…",
                                        fontSize = 11.sp, color = Color(theme.pending)
                                    )
                                }
                            }
                            if (picking) Checkbox(track.uri in selected, null) else if (busy) {
                                CircularProgressIndicator(
                                    Modifier.size(22.dp).padding(end = 6.dp),
                                    color = Color(theme.pending), strokeWidth = 2.dp
                                )
                            } else {
                                TextButton(
                                    onClick = { startAnalysis(track) },
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) { Text("分析", color = ProtoAccent, fontSize = 14.sp) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (pending.isEmpty()) {
                    val remaining = (viewport - used).coerceAtLeast(120.dp)
                    Box(Modifier.fillMaxWidth().height(remaining), contentAlignment = Alignment.Center) {
                        Text("暂无匹配的待分析音频", color = muted, fontSize = 14.sp)
                    }
                }
                tracks.find { it.uri == playing }?.let {
                    Text(
                        "试听 · " + it.name + "　%d:%02d".format(elapsed / 60000, elapsed / 1000 % 60),
                        color = muted, fontSize = 13.sp
                    )
                }
            }
        }
        if (picking) {
            val batch = matches.filter { it.uri in selected }
            Button({ previewBatch(batch, true) }, Modifier.fillMaxWidth(), enabled = batch.isNotEmpty() && !deleting) {
                Text("删除（${batch.size}）")
            }
        }
    }

    menu?.let { track ->
        val readyTrack = track.status == "就绪"
        val actions = buildList {
            if (readyTrack && track.isClip) {
                add(DialogAction("设为默认") {
                    menu = null
                    scope.launch { coordinator.selectDefault(track.uri); defaultChanged(track.uri) }
                })
                add(DialogAction("试唱") {
                    menu = null
                    stop()
                    val seconds = Prefs.shared(ctx).getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds)
                    RingActivity.preview(ctx, Alarm(ringUri = track.uri, singing = true, targetSeconds = seconds))
                })
            }
            if (track.isClip) add(DialogAction("重命名") { menu = null; renaming = track })
            if (track.status == "分析中" || track.status == "等待分析") {
                add(DialogAction("取消分析") { menu = null; scope.launch { AnalysisJobs.cancel(ctx, coordinator, track.uri) } })
            } else {
                add(DialogAction(if (readyTrack) "重新分析" else "分析") { menu = null; startAnalysis(track) })
            }
            if (readyTrack) add(DialogAction("删除已分析") { menu = null; previewDeletion(track, false) })
            add(DialogAction("从列表中删除") { menu = null; previewDeletion(track, true) })
            add(DialogAction("取消") { menu = null })
        }
        SingAlarmDialog(track.name, actions) { menu = null }
    }
    renaming?.let { track ->
        var name by rememberSaveable(track.uri) { mutableStateOf(track.name) }
        SingAlarmDialog("重命名", emptyList(), body = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                label = { Text("片段名称") }, singleLine = true)
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                TextButton({ renaming = null }) { Text("取消") }
                TextButton({
                    scope.launch { coordinator.renameTrack(track.uri, name); renaming = null }
                }, enabled = name.isNotBlank()) { Text("保存") }
            }
        }) { renaming = null }
    }
}

@Composable
private fun LibrarySpectrum(name: String, playing: Boolean) {
    val theme = LocalAppTheme.current
    val phase = if (playing) {
        val animation = rememberInfiniteTransition(label = "试听频谱")
        animation.animateFloat(
            initialValue = 0f, targetValue = 6.283f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "频谱幅度"
        ).value
    } else 0f
    androidx.compose.foundation.Canvas(Modifier.size(42.dp, 32.dp)) {
        for (i in 0..8) {
            val scale = if (playing) .62 + .38 * kotlin.math.cos(phase + i * .7) else 1.0
            val height = (size.height * (.2 + .7 * kotlin.math.abs(kotlin.math.sin((i + 1) * (name.length + .8)))) * scale).toFloat()
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(theme.accent), Color(theme.muted))),
                androidx.compose.ui.geometry.Offset(i * 4.8.dp.toPx(), (size.height - height) / 2),
                androidx.compose.ui.geometry.Size(3.dp.toPx(), height),
                androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
            )
        }
    }
}
