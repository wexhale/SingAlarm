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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.Dp
import androidx.activity.compose.BackHandler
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
    side: Dp,
    onBack: () -> Unit,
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
    var tab by rememberSaveable { mutableStateOf(initialLibraryTab(tracks)) }
    var importMenuOpen by rememberSaveable { mutableStateOf(false) }
    fun imported(count: Int) {
        tab = tabAfterImport(tab, count)
        if (count > 0) query = ""
    }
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
            if (!created) {
                query = clip.name
                tab = initialLibraryTab(listOf(clip))
            }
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
        SingAlarmDialog(title, listOf(DialogAction("取消") { confirmation = null }, DialogAction(action, danger = true) {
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

    fun importUris(uris: List<Uri>) {
        if (uris.isNotEmpty()) scope.launch {
            importing = true
            try {
                val batch = importDocuments(ctx, dao, uris)
                val added = batch.items.count { it.added }
                imported(added)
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

    val multiplePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::importUris)
    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUris(listOf(uri))
    }

    suspend fun importDeviceAudio() {
        importing = true
        try {
            val (added, skipped) = scanDeviceAudio(ctx, dao, tracks)
            imported(added)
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

    val visible = if (tab == LibraryTab.READY) ready else pending
    val visibleUris = visible.map { it.uri }
    fun exitManagement() {
        if (!deleting) {
            selected = emptySet()
            picking = false
        }
    }
    BackHandler(picking) { exitManagement() }
    LaunchedEffect(tracks) { selected = selected.intersect(tracks.map { it.uri }.toSet()) }
    if (importMenuOpen) LibraryImportDialog(
        onScan = { importMenuOpen = false; oneClickImport() },
        onFile = { importMenuOpen = false; singlePicker.launch(arrayOf("audio/*")) },
        onDismiss = { importMenuOpen = false }
    )
    Column(Modifier.fillMaxSize()) {
        if (picking) {
            Row(Modifier.fillMaxWidth().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
                SmoothIconButton(::exitManagement, enabled = !deleting) { Icon(Icons.Default.Close, "退出管理") }
                Text(libraryHeaderCountText(true, matches.size, selected.size), Modifier.weight(1f))
                SmoothTextButton({ selected = toggleTabSelectAll(selected, visibleUris) }, enabled = !deleting && visible.isNotEmpty()) {
                    Text(if (visible.isNotEmpty() && selected.containsAll(visibleUris)) "取消全选" else "全选")
                }
                SmoothTextButton(::exitManagement, enabled = !deleting, accent = false) { Text("取消") }
            }
        } else AppHeader("铃声库", side, onBack, {}, {}) {
            SmoothIconButton({ importMenuOpen = true }, enabled = !importing, accent = true) {
                if (importing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.FileUpload, "导入音频", tint = ProtoAccent)
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.height(2.dp))
            BasicTextField(query, { query = it }, Modifier.fillMaxWidth()
                .background(Color(theme.card), shape).border(1.dp, Color(theme.border), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp), singleLine = true,
                textStyle = TextStyle(color = Color(theme.foreground), fontSize = 16.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ProtoAccent),
                decorationBox = { inner ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = muted)
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("搜索歌曲或歌手", color = muted)
                            inner()
                        }
                        if (query.isNotEmpty()) Icon(Icons.Default.Close, "清空搜索",
                            Modifier.size(24.dp).clickable { query = "" }, tint = muted)
                    }
                })
            Row(Modifier.fillMaxWidth().background(Color(theme.foreground).copy(alpha = .06f), RoundedCornerShape(14.dp)).padding(4.dp)) {
                LibraryTab.values().forEach { target ->
                    val active = target == tab
                    val tabInteraction = remember { MutableInteractionSource() }
                    val tabBg by animateColorAsState(if (active) Color(theme.card) else Color.Transparent, SmoothMotion.colorSpec(), label = "libTabBg")
                    val tabBorder by animateColorAsState(if (active) Color(theme.border) else Color.Transparent, SmoothMotion.colorSpec(), label = "libTabBorder")
                    val tabText by animateColorAsState(if (active) ProtoAccent else muted, SmoothMotion.colorSpec(), label = "libTabText")
                    Box(Modifier.weight(1f)
                        .clip(shape)
                        .background(tabBg)
                        .border(1.dp, tabBorder, shape)
                        .clickable(
                            interactionSource = tabInteraction,
                            indication = rememberSmoothIndication(accent = active)
                        ) { tab = target }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(if (target == LibraryTab.READY) "已分析 ${ready.size}" else "待分析 ${pending.size}",
                            color = tabText)
                    }
                }
            }
            if (!picking) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(libraryHeaderCountText(false, matches.size, 0), Modifier.weight(1f), color = muted)
                SmoothOutlinedButton({ stop(); picking = true }, shape = CircleShape) { Text("管理") }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (visible.isEmpty()) item { Text("暂无匹配的歌曲", Modifier.padding(16.dp), color = muted) }
                items(visible, key = { it.uri }) { track ->
                    val active = playing == track.uri
                    val analyzed = track.status == "就绪"
                    val percent = progress[track.uri]
                    val busy = track.status == "等待分析" || track.status == "分析中"
                    val card = RoundedCornerShape(16.dp)
                    val cardInteraction = remember { MutableInteractionSource() }
                    val cardBg by animateColorAsState(if (active) ProtoAccent.copy(alpha = .12f) else Color(theme.card), SmoothMotion.colorSpec(), label = "trackBg")
                    val cardBorder by animateColorAsState(if (active) ProtoAccent else Color(theme.border), SmoothMotion.colorSpec(), label = "trackBorder")
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .clip(card)
                        .background(cardBg)
                        .border(1.dp, cardBorder, card)
                        .combinedClickable(
                            interactionSource = cardInteraction,
                            indication = rememberSmoothIndication(accent = active),
                            onClick = {
                                if (picking) toggle(track.uri) else if (analyzed) play(track) else startAnalysis(track)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (picking) toggle(track.uri) else menu = track
                            },
                            onLongClickLabel = "歌曲管理"
                        ).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        LibrarySpectrum(track.name, active, !analyzed && track.status != "分析中")
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color(theme.foreground))
                            val prefix = if (active) "试听中 %02d:%02d · ".format(elapsed / 60000, elapsed / 1000 % 60) else ""
                            Text(prefix + track.artist.ifBlank { "本地音频" } + " · " + formatDuration(track.durationMs),
                                color = if (active) ProtoAccent else muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val status = when (track.status) {
                                "分析中" -> percent?.let { "分析进度 $it%" } ?: "正在分析…"
                                "等待分析" -> "等待分析…"
                                "分析失败" -> "上次分析失败"
                                else -> null
                            }
                            if (status != null) Text(status, color = Color(theme.pending), fontSize = 12.sp)
                        }
                        when {
                            picking -> Checkbox(track.uri in selected, null)
                            analyzed -> SmoothIconButton({ play(track) }, accent = true) {
                                Icon(if (active) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (active) "暂停" else "试听", tint = ProtoAccent)
                            }
                            track.status == "分析中" && percent != null -> {
                                val color = Color(theme.pending)
                                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                                    androidx.compose.foundation.Canvas(Modifier.size(28.dp)) {
                                        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                                        drawCircle(color.copy(alpha = .22f), style = stroke)
                                        drawArc(color, -90f, percent.coerceIn(0, 100) * 3.6f, false, style = stroke)
                                    }
                                    Text("$percent", color = color, fontSize = 10.sp)
                                }
                            }
                            busy -> CircularProgressIndicator(Modifier.size(20.dp), color = Color(theme.pending), strokeWidth = 2.dp)
                            else -> SmoothTextButton({ startAnalysis(track) }) { Text("分析", color = ProtoAccent) }
                        }
                    }
                }
            }
            if (picking) SmoothButton({ previewBatch(tracks.filter { it.uri in selected }, true) }, Modifier.fillMaxWidth(),
                enabled = selected.isNotEmpty() && !deleting,
                accent = false,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8A80), contentColor = Color(0xFF1A0806))) {
                Text("删除（${selected.size}）")
            }
        }
    }

    menu?.let { original ->
        val track = tracks.firstOrNull { it.uri == original.uri }
        if (track != null) LibraryTrackMenu(track, { action ->
            menu = null
            when (action) {
                TrackMenuAction.DEFAULT -> scope.launch { coordinator.selectDefault(track.uri); defaultChanged(track.uri) }
                TrackMenuAction.TRIAL -> {
                    stop()
                    val seconds = Prefs.shared(ctx).getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds)
                    RingActivity.preview(ctx, Alarm(ringUri = track.uri, singing = true, targetSeconds = seconds))
                }
                TrackMenuAction.RENAME -> renaming = track
                TrackMenuAction.ANALYZE, TrackMenuAction.REANALYZE -> startAnalysis(track)
                TrackMenuAction.CANCEL_ANALYSIS -> scope.launch { AnalysisJobs.cancel(ctx, coordinator, track.uri) }
                TrackMenuAction.DELETE_ANALYSIS -> previewDeletion(track, false)
                TrackMenuAction.REMOVE -> previewDeletion(track, true)
            }
        }) { menu = null }
    }
    renaming?.let { track ->
        var name by rememberSaveable(track.uri) { mutableStateOf(track.name) }
        SingAlarmDialog("重命名", emptyList(), body = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                label = { Text("片段名称") }, singleLine = true)
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                SmoothTextButton({ renaming = null }, accent = false) { Text("取消") }
                SmoothTextButton({
                    scope.launch { coordinator.renameTrack(track.uri, name); renaming = null }
                }, enabled = name.isNotBlank()) { Text("保存") }
            }
        }) { renaming = null }
    }
}

@Composable
private fun LibrarySpectrum(name: String, playing: Boolean, dimmed: Boolean) {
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
                Brush.verticalGradient(listOf(Color(if (dimmed) theme.muted else theme.accent), Color(theme.muted))),
                androidx.compose.ui.geometry.Offset(i * 4.8.dp.toPx(), (size.height - height) / 2),
                androidx.compose.ui.geometry.Size(3.dp.toPx(), height),
                androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
            )
        }
    }
}
