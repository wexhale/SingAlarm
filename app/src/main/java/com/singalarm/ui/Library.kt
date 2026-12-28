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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singalarm.R
import com.singalarm.analysis.DraftAnalysisState
import com.singalarm.analysis.TrackAnalysis
import com.singalarm.analysis.RingtoneAnalysisCoordinator
import com.singalarm.system.RingSessionBus
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import com.singalarm.data.*
import com.singalarm.system.AlarmScheduler
import kotlinx.coroutines.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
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
        ?: context.getString(R.string.library_audio_fallback_name)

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
                    .first { it == null || TrackStatus.isReady(it.status) || TrackStatus.isFailed(it.status) }
                if (!TrackStatus.isFailed(terminal?.status.orEmpty())) ownership(app, track.uri, false)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                coordinator.discardNewClip(track.uri)
                ownership(app, track.uri, false)
                withContext(Dispatchers.Main) {
                    val localizedCtx = com.singalarm.system.AppLanguage.wrapContext(app)
                    Toast.makeText(localizedCtx, localizedCtx.getString(R.string.library_cannot_analyze_toast, track.localizedName(localizedCtx)), Toast.LENGTH_LONG).show()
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
        tracks.filter { TrackStatus.isReady(it.status) && owns(ctx, it.uri) }.forEach { ownership(ctx, it.uri, false) }
    }
}

internal fun libraryHeaderCountText(context: Context, picking: Boolean, matches: Int, selected: Int): String =
    if (picking) context.getString(R.string.library_count_selected, selected, matches)
    else context.getString(R.string.library_count_total, matches)

internal fun libraryHeaderCountText(picking: Boolean, matches: Int, selected: Int) =
    if (picking) "已选 ${selected} 首，共 ${matches} 首" else "共 ${matches} 首"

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
            uriText, name, TrackStatus.UNANALYZED,
            artist = knownArtist?.takeIf { it.isNotBlank() } ?: metadata.first,
            durationMs = if (knownDuration > 0) knownDuration else metadata.second
        )
    )
    if (rowId != -1L) {
        existing += uriText
        true
    } else false
}

private enum class ScanDialogStep { RANGE, CONFIRM }

/** 预扫描全机音频元数据（不入库），供时长范围筛选与确认。 */
private suspend fun prescanDeviceAudio(ctx: Context): List<ScannedAudioCandidate> =
    withContext(Dispatchers.IO) {
        val candidates = mutableListOf<ScannedAudioCandidate>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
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
                currentCoroutineContext().ensureActive()
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn)
                )
                val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() }
                    ?: cursor.getString(nameColumn)?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                    ?: ctx.getString(R.string.library_audio_fallback_name)
                val artist = cursor.getString(artistColumn)
                    ?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }.orEmpty()
                val duration = cursor.getLong(durationColumn)
                candidates += ScannedAudioCandidate(uri.toString(), title, artist, duration)
            }
        }
        candidates
    }

/** 批量导入已筛选的扫描音频至未分析列表，返回（新增数，跳过数）。 */
private suspend fun importScannedCandidates(
    ctx: Context,
    dao: AlarmDao,
    tracks: List<Track>,
    candidates: List<ScannedAudioCandidate>
): Pair<Int, Int> = withContext(Dispatchers.IO) {
    var added = 0
    var skipped = 0
    val existing = tracks.map { it.uri }.toMutableSet()
    for (candidate in candidates) {
        currentCoroutineContext().ensureActive()
        if (importTrack(
                ctx, dao, existing, Uri.parse(candidate.uri),
                candidate.title, candidate.artist, candidate.durationMs
            )
        ) added++ else skipped++
    }
    added to skipped
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Library(
    dao: AlarmDao,
    tracks: List<Track>,
    defaultUri: String,
    selectedUri: String,
    side: Dp,
    onBack: () -> Unit,
    onSelectTrack: (Track) -> Unit,
    defaultChanged: (String) -> Unit,
    progressBannerSong: String? = null,
    onOpenProgressBanner: () -> Unit = {},
    selectionMode: Boolean = true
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
    var importMenuOpen by rememberSaveable { mutableStateOf(false) }
    var scannedCandidates by remember { mutableStateOf<List<ScannedAudioCandidate>?>(null) }
    var scanRange by remember { mutableStateOf(ScanDurationRange.DEFAULT) }
    var scanStep by remember { mutableStateOf<ScanDialogStep?>(null) }
    fun imported(count: Int) {
        if (count > 0) query = ""
    }
    val progress by TrackAnalysis.progress.collectAsState()
    val coordinator = remember(ctx) { RingtoneAnalysisCoordinator.get(ctx) }
    val defaultReq by coordinator.defaultRequest.collectAsState()
    var defaultDialogPanel by rememberSaveable { mutableStateOf<AnalysisPanel?>(null) }
    LaunchedEffect(defaultReq) {
        val req = defaultReq
        when {
            req == null -> defaultDialogPanel = null
            req.state == DraftAnalysisState.READY -> {
                val songName = ringtoneDisplayName(ctx, req.uri, tracks)
                coordinator.confirmDefault(req.id)
                defaultChanged(req.uri)
                defaultDialogPanel = null
                Toast.makeText(ctx, ctx.getString(R.string.library_default_set_toast, songName), Toast.LENGTH_SHORT).show()
            }
            req.state == DraftAnalysisState.FAILED -> defaultDialogPanel = AnalysisPanel.FAILED
            !req.background && defaultDialogPanel == null -> defaultDialogPanel = AnalysisPanel.PROGRESS
        }
    }
    LaunchedEffect(tracks) { AnalysisJobs.finishReady(ctx, tracks) }
    tracks.firstOrNull { TrackStatus.isFailed(it.status) && AnalysisJobs.owns(ctx, it.uri) }?.let { failed ->
        RingtoneAnalysisDialog(AnalysisPanel.FAILED, failed.localizedName(ctx), false, null, failed.detail, {},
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
            if (!BuiltinRingtones.applyDataSource(ctx, p, track.uri)) {
                p.setDataSource(ctx, Uri.parse(track.uri))
            }
            p.setOnCompletionListener{ if(player===it) stop() }
            p.setOnErrorListener{failed,_,_->
                if(player===failed) {stop();Toast.makeText(ctx,ctx.getString(R.string.library_play_failed_toast),Toast.LENGTH_LONG).show()}
                true
            }
            p.setOnPreparedListener{if(player===it) { if (RingSessionBus.activeSession.value == null) it.start() else stop() }}
            playing=track.uri;p.prepareAsync()
        }.onFailure{stop();Toast.makeText(ctx,ctx.getString(R.string.library_play_failed_toast),Toast.LENGTH_LONG).show()}
    }

    fun startAnalysis(track: Track) {
        if (BuiltinRingtones.isBuiltinUri(track.uri)) return
        if (TrackStatus.isBusy(track.status)) return
        scope.launch { coordinator.startLibrary(track.uri, replace = TrackStatus.isReady(track.status)) }
    }

    rangeSource?.let { source ->
        RingtoneRangeSheet(source, dao, dismiss = { rangeSource = null }) { clip, analyze, reused ->
            rangeSource = null
            query = ""
            val needsAnalyze = analyze && !TrackStatus.isReady(clip.status)
            if (needsAnalyze) {
                scope.launch { coordinator.startLibrary(clip.uri) }
            }
            val clipTitle = clip.localizedName(ctx)
            val toast = when {
                reused && needsAnalyze -> ctx.getString(R.string.library_clip_reused_analyzing, clipTitle)
                reused -> ctx.getString(R.string.library_clip_reused, clipTitle)
                needsAnalyze -> ctx.getString(R.string.library_clip_saved_analyzing)
                else -> ctx.getString(R.string.library_clip_saved, clipTitle)
            }
            Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show()
        }
    }

    val deletion = remember(ctx) { LibraryDeletion(ctx) }
    var picking by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf(false) }
    fun toggle(uri: String) {
        if (!deleting && !BuiltinRingtones.isBuiltinUri(uri)) {
            selected = if (uri in selected) selected - uri else selected + uri
        }
    }
    var confirmation by remember { mutableStateOf<Triple<List<Track>, Boolean, List<DeletionImpact>>?>(null) }
    fun previewBatch(batch: List<Track>, remove: Boolean) {
        val deletable = batch.filter(::isDeletableTrack)
        if (deleting || deletable.isEmpty()) return
        deleting = true
        scope.launch {
            try {
                val affected = ScheduleCoordinator.serial { deletable.flatMap { deletion.affected(it.uri) } }
                confirmation = Triple(deletable, remove, affected)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(ctx, ctx.getString(R.string.library_load_affected_failed_toast), Toast.LENGTH_LONG).show()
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
        val action = stringResource(if (visible.any { it.willClose }) R.string.library_delete_and_disable_action else R.string.common_delete)
        val title = if (remove) stringResource(R.string.library_remove_tracks_title, batch.size)
            else stringResource(R.string.library_delete_analysis_title, batch.single().localizedName(ctx))
        SingAlarmDialog(title, listOf(DialogAction(stringResource(R.string.common_cancel)) { confirmation = null }, DialogAction(action, danger = true) {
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
                        if (defaultUri == track.uri) defaultChanged("")
                        true
                    }
                    if (picking) {
                        selected = failed
                        picking = failed.isNotEmpty()
                    }
                    if (confirmation == null) {
                        val deletedCount = batch.size - failed.size
                        val result = if (failed.isEmpty()) ctx.getString(R.string.library_deleted_summary, deletedCount)
                            else ctx.getString(R.string.library_deleted_with_failures, deletedCount, failed.size)
                        Toast.makeText(ctx, result, Toast.LENGTH_LONG).show()
                    }
                } finally {
                    deleting = false
                }
            }
        }), body = {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)) {
                if (remove) Text(stringResource(R.string.library_delete_keep_original_note))
                Text(stringResource(R.string.library_delete_will_disable_count, visible.count { it.willClose }))
                val sep = stringResource(R.string.list_separator)
                visible.forEach { impact ->
                    val alarm = impact.alarm
                    val details = listOf(alarm.timeText(), alarm.label, alarm.ruleText(ctx))
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    val effects = buildList {
                        if (impact.willClose) add(ctx.getString(R.string.library_impact_will_disable))
                        if (impact.cancelNap) add(ctx.getString(R.string.library_impact_cancel_snooze))
                        if (alarm.id == ringingId) add(ctx.getString(R.string.library_impact_keep_ringing))
                    }
                    Text("$details\n${effects.joinToString(sep)}", Modifier.padding(bottom = 12.dp),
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
                val sep = ctx.getString(R.string.list_separator)
                val message = buildString {
                    append(ctx.getString(R.string.library_import_summary, added))
                    val skipped = batch.items.count { it.track != null && !it.added }
                    if (skipped > 0) append(ctx.getString(R.string.library_import_skipped_part, skipped))
                    if (batch.failures.isNotEmpty()) append(ctx.getString(R.string.library_import_failed_part, batch.failures.joinToString(sep)))
                }
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            } finally {
                importing = false
            }
        }
    }

    val multiplePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::importUris)

    suspend fun prescanForRangeDialog() {
        importing = true
        try {
            val candidates = prescanDeviceAudio(ctx)
            if (candidates.isEmpty()) {
                Toast.makeText(ctx, ctx.getString(R.string.library_scan_no_audio_toast), Toast.LENGTH_LONG).show()
            } else {
                scannedCandidates = candidates
                scanRange = loadSavedScanDurationRange(ctx)
                scanStep = ScanDialogStep.RANGE
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Toast.makeText(ctx, ctx.getString(R.string.library_scan_failed_toast), Toast.LENGTH_LONG).show()
        } finally {
            importing = false
        }
    }

    fun confirmScanImport() {
        val candidates = scannedCandidates ?: return
        val range = scanRange.normalize()
        scanStep = null
        scannedCandidates = null
        scope.launch {
            importing = true
            try {
                val filtered = filterScanCandidates(candidates, range)
                val (added, skipped) = importScannedCandidates(ctx, dao, tracks, filtered)
                saveScanDurationRange(ctx, range)
                imported(added)
                val message = buildString {
                    append(ctx.getString(R.string.library_import_summary, added))
                    if (skipped > 0) append(ctx.getString(R.string.library_import_skipped_part, skipped))
                }
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(ctx, ctx.getString(R.string.library_scan_failed_toast), Toast.LENGTH_LONG).show()
            } finally {
                importing = false
            }
        }
    }

    val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { prescanForRangeDialog() }
        else {
            Toast.makeText(ctx, ctx.getString(R.string.library_audio_permission_denied_toast), Toast.LENGTH_LONG).show()
            multiplePicker.launch(arrayOf("audio/*"))
        }
    }

    fun oneClickImport() {
        if (importing) return
        if (ctx.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED) {
            scope.launch { prescanForRangeDialog() }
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
    val matches = remember(ctx, tracks, query) {
        matchingTracks(tracks, query, { it.localizedName(ctx) }, { it.localizedArtist(ctx) })
    }
    val ordered = remember(ctx, matches, defaultUri) {
        orderLibraryTracks(matches, defaultUri) { it.localizedName(ctx) }
    }
    val sections = ordered.sections
    val visible = ordered.visible
    val deletableVisibleUris = remember(visible) { visible.filter(::isDeletableTrack).map { it.uri } }
    val sectionPositions = ordered.sectionPositions
    val listState = rememberLazyListState()
    var initialScrollDone by rememberSaveable(selectionMode) { mutableStateOf(false) }
    LaunchedEffect(selectionMode, visible) {
        if (initialScrollDone || visible.isEmpty()) return@LaunchedEffect
        initialScrollDone = true
        val targetIndex = initialLibraryScrollTargetIndex(visible, selectionMode, selectedUri) ?: return@LaunchedEffect
        listState.scrollToItem(targetIndex)
        val info = snapshotFlow { listState.layoutInfo }
            .first { layout ->
                layout.viewportEndOffset > layout.viewportStartOffset &&
                    layout.visibleItemsInfo.any { it.index == targetIndex }
            }
        val item = info.visibleItemsInfo.firstOrNull { it.index == targetIndex }
        if (item != null) {
            val viewportHeight = info.viewportEndOffset - info.viewportStartOffset
            val desiredTop = ((viewportHeight - item.size) / 2).coerceAtLeast(0)
            if (item.offset < desiredTop) {
                listState.scrollBy((item.offset - desiredTop).toFloat())
            }
        }
    }
    var activeIndexLetter by remember { mutableStateOf<String?>(null) }
    var lastIndexTickMs by remember { mutableLongStateOf(Long.MIN_VALUE) }
    LaunchedEffect(ctx) { WheelTickPlayer.prepare(ctx) }
    val scrolledLetter by remember(ctx, ordered, listState) {
        derivedStateOf {
            scrolledIndexLetter(ordered, listState.firstVisibleItemIndex) { it.localizedName(ctx) }
        }
    }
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
        onFile = { importMenuOpen = false; multiplePicker.launch(arrayOf("audio/*")) },
        onDismiss = { importMenuOpen = false }
    )
    val activeCandidates = scannedCandidates
    val activeScanStep = scanStep
    if (activeCandidates != null && activeScanStep != null) {
        val existingUris = remember(tracks) { tracks.mapTo(HashSet(tracks.size)) { it.uri } }
        val summary = remember(activeCandidates, existingUris, scanRange) {
            summarizeScanCandidates(activeCandidates, existingUris, scanRange)
        }
        when (activeScanStep) {
            ScanDialogStep.RANGE -> ScanDurationRangeDialog(
                range = scanRange,
                summary = summary,
                onRangeUpdate = { transform -> scanRange = transform(scanRange) },
                onNext = { if (summary.newCount > 0) scanStep = ScanDialogStep.CONFIRM },
                onDismiss = { scanStep = null; scannedCandidates = null }
            )
            ScanDialogStep.CONFIRM -> ScanImportConfirmDialog(
                range = scanRange,
                summary = summary,
                onBackToRange = { scanStep = ScanDialogStep.RANGE },
                onConfirm = { confirmScanImport() },
                onDismiss = { scanStep = null; scannedCandidates = null }
            )
        }
    }
    val libraryIconSize = 26.dp
    val libraryCheckboxSize = 28.dp
    Column(Modifier.fillMaxSize()) {
        AppHeader(AppPage.LIBRARY, side, if (picking) (::exitManagement) else onBack, {}, {}) {
            if (!picking) {
                SmoothIconButton({ importMenuOpen = true }, modifier = Modifier.size(44.dp), enabled = !importing, accent = true) {
                    if (importing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(SingAlarmIcons.FileUpload, stringResource(R.string.library_import_audio), Modifier.size(SingAlarmIconSize.TopBarAction), tint = ProtoAccent)
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.height(2.dp))
            if (progressBannerSong != null) {
                val progressBannerTitle = stringResource(R.string.library_banner_progress)
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ProtoAccent.copy(alpha = 0.12f))
                        .border(1.dp, ProtoAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onOpenProgressBanner)
                        .semantics {
                            contentDescription = progressBannerTitle
                            stateDescription = progressBannerSong
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(progressBannerTitle, color = ProtoAccent, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(progressBannerSong, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(SingAlarmIcons.ChevronRight, null, tint = ProtoAccent)
                }
            }
            val backgroundDefaultReq = defaultReq?.takeIf { it.background && it.state == DraftAnalysisState.ANALYZING }
            if (backgroundDefaultReq != null) {
                val defaultBannerSong = ringtoneDisplayName(ctx, backgroundDefaultReq.uri, tracks)
                val defaultBannerTitle = stringResource(R.string.library_banner_default)
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ProtoAccent.copy(alpha = 0.12f))
                        .border(1.dp, ProtoAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { defaultDialogPanel = AnalysisPanel.PROGRESS }
                        .semantics {
                            contentDescription = defaultBannerTitle
                            stateDescription = defaultBannerSong
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(defaultBannerTitle, color = ProtoAccent, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(defaultBannerSong, color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(SingAlarmIcons.ChevronRight, null, tint = ProtoAccent)
                }
            }
            BasicTextField(query, { query = it }, Modifier.fillMaxWidth()
                .background(Color(theme.card), shape).border(1.dp, Color(theme.border), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp), singleLine = true,
                textStyle = TextStyle(color = Color(theme.foreground), fontSize = 16.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ProtoAccent),
                decorationBox = { inner ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(SingAlarmIcons.Search, null, Modifier.size(libraryIconSize), tint = NormalIconTint)
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text(stringResource(R.string.library_search_placeholder), color = muted)
                            inner()
                        }
                        if (query.isNotEmpty()) Icon(SingAlarmIcons.Clear, stringResource(R.string.library_search_clear_cd),
                            Modifier.size(libraryIconSize).clickable { query = "" }, tint = NormalIconTint)
                    }
                })
            if (picking) {
                val allSelected = deletableVisibleUris.isNotEmpty() && selected.containsAll(deletableVisibleUris)
                val hasSelection = selected.isNotEmpty()
                val countCd = libraryHeaderCountText(ctx, true, deletableVisibleUris.size, selected.size)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f)
                            .clearAndSetSemantics {
                                contentDescription = countCd
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            SingAlarmIcons.AlarmChecked,
                            null,
                            Modifier.size(libraryIconSize),
                            tint = if (hasSelection) ProtoAccent else muted
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                "${selected.size}",
                                color = if (hasSelection) ProtoAccent else muted,
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                            Text(
                                "/ ${deletableVisibleUris.size}",
                                color = muted,
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                    SmoothIconButton(
                        { selected = toggleTabSelectAll(selected, deletableVisibleUris) },
                        modifier = Modifier.size(44.dp),
                        enabled = !deleting && deletableVisibleUris.isNotEmpty(),
                        accent = allSelected
                    ) {
                        Icon(
                            if (allSelected) SingAlarmIcons.DeselectAll else SingAlarmIcons.SelectAll,
                            stringResource(if (allSelected) R.string.library_deselect_all else R.string.library_select_all),
                            Modifier.size(libraryIconSize),
                            tint = if (allSelected) ProtoAccent else NormalIconTint
                        )
                    }
                }
            } else {
                val countCd = libraryHeaderCountText(ctx, false, matches.size, 0)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier.weight(1f)
                            .clearAndSetSemantics {
                                contentDescription = countCd
                            },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            SingAlarmIcons.QueueMusic,
                            null,
                            Modifier.size(libraryIconSize),
                            tint = NormalIconTint
                        )
                        Text(
                            "${matches.size}",
                            color = muted,
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            )
                        )
                    }
                    SmoothIconButton(
                        { stop(); picking = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            SingAlarmIcons.Checklist,
                            stringResource(R.string.library_manage),
                            Modifier.size(libraryIconSize),
                            tint = NormalIconTint
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = if (sections.isNotEmpty()) 18.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (visible.isEmpty()) item { Text(stringResource(R.string.library_empty_matches), Modifier.padding(16.dp), color = muted) }
                    items(visible, key = { it.uri }) { track ->
                        val active = playing == track.uri
                        val analyzed = TrackStatus.isReady(track.status)
                        val isBuiltin = BuiltinRingtones.isBuiltinUri(track.uri)
                        val isSelected = shouldHighlightTrackSelection(selectionMode, picking, track.uri, selectedUri)
                        val isDefault = track.uri == defaultUri
                        val percent = progress[track.uri]
                        val busy = TrackStatus.isBusy(track.status)
                        val trackTitle = track.localizedName(ctx)
                        val trackArtist = track.localizedArtist(ctx)
                        val card = RoundedCornerShape(16.dp)
                        val cardInteraction = remember { MutableInteractionSource() }
                        val cardBg by animateColorAsState(if (isSelected) ProtoAccent.copy(alpha = .12f) else Color(theme.card), SmoothMotion.colorSpec(), label = "trackBg")
                        val cardBorder by animateColorAsState(if (isSelected) ProtoAccent else Color(theme.border), SmoothMotion.colorSpec(), label = "trackBorder")
                        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
                            .clip(card)
                            .background(cardBg)
                            .border(1.dp, cardBorder, card)
                            .combinedClickable(
                                interactionSource = cardInteraction,
                                indication = rememberSmoothIndication(accent = isSelected),
                                onClick = {
                                    if (picking) {
                                        if (!isBuiltin) {
                                            WheelTickPlayer.playSelect(ctx)
                                            toggle(track.uri)
                                        }
                                    } else if (selectionMode) {
                                        WheelTickPlayer.playSelect(ctx)
                                        onSelectTrack(track)
                                    } else {
                                        WheelTickPlayer.playSelect(ctx)
                                        play(track)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (picking) {
                                        if (!isBuiltin) toggle(track.uri)
                                    } else {
                                        menu = track
                                    }
                                },
                                onLongClickLabel = stringResource(R.string.library_long_click_manage)
                            ).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val previewCd = stringResource(if (active) R.string.library_preview_pause_cd else R.string.library_preview_play_cd, trackTitle)
                            Box(
                                Modifier
                                    .size(width = 48.dp, height = 44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(
                                        enabled = !picking,
                                        role = Role.Button,
                                        onClickLabel = stringResource(if (active) R.string.library_preview_pause else R.string.library_preview_play)
                                    ) { play(track) }
                                    .semantics {
                                        contentDescription = previewCd
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                LibrarySpectrum(trackTitle, active, !analyzed)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        trackTitle,
                                        modifier = Modifier.weight(1f, fill = false),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = Color(theme.foreground)
                                    )
                                    if (isBuiltin) {
                                        Text(
                                            stringResource(R.string.ringtone_badge_builtin),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(theme.foreground).copy(alpha = 0.08f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                            color = muted,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    if (isDefault) {
                                        Text(
                                            stringResource(R.string.ringtone_badge_default),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(ProtoAccent.copy(alpha = 0.16f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                            color = ProtoAccent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                                val prefix = if (active) stringResource(R.string.library_previewing_prefix, elapsed / 60000, elapsed / 1000 % 60) else ""
                                Text(prefix + trackArtist + " · " + formatDuration(track.durationMs),
                                    color = if (active) ProtoAccent else muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val status = when (TrackStatus.normalize(track.status)) {
                                    TrackStatus.ANALYZING -> percent?.let { stringResource(R.string.library_status_analyzing_pct, it) }
                                        ?: stringResource(R.string.library_status_analyzing)
                                    TrackStatus.QUEUED -> stringResource(R.string.library_status_queued)
                                    TrackStatus.FAILED -> stringResource(R.string.library_status_failed)
                                    else -> null
                                }
                                if (status != null) Text(status, color = Color(theme.pending), fontSize = 12.sp)
                            }
                            when {
                                picking && isBuiltin -> Box(Modifier.size(44.dp))
                                picking -> {
                                    val checked = track.uri in selected
                                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        Icon(
                                            if (checked) SingAlarmIcons.AlarmChecked else SingAlarmIcons.AlarmUnchecked,
                                            stringResource(if (checked) R.string.common_selected else R.string.common_unselected),
                                            Modifier.size(libraryCheckboxSize),
                                            tint = if (checked) ProtoAccent else muted.copy(alpha = 0.72f)
                                        )
                                    }
                                }
                                TrackStatus.isAnalyzing(track.status) && percent != null -> {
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
                                busy -> CircularProgressIndicator(Modifier.size(22.dp), color = Color(theme.pending), strokeWidth = 2.dp)
                                analyzed -> Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                    Icon(SingAlarmIcons.GraphicEq, stringResource(R.string.library_analyzed_cd), tint = ProtoAccent, modifier = Modifier.size(libraryIconSize))
                                }
                                else -> SmoothIconButton({ stop(); startAnalysis(track) }, modifier = Modifier.size(44.dp), accent = false) {
                                    Icon(SingAlarmIcons.GraphicEq, stringResource(R.string.library_analyze_cd), tint = muted, modifier = Modifier.size(libraryIconSize))
                                }
                            }
                        }
                    }
                }
                if (sections.isNotEmpty()) {
                    PinyinIndexBar(
                        availableLetters = sectionPositions.keys,
                        highlightedLetter = activeIndexLetter ?: scrolledLetter,
                        draggingLetter = activeIndexLetter,
                        modifier = Modifier.align(Alignment.CenterEnd),
                        onLetterChange = { letter ->
                            if (letter != activeIndexLetter) {
                                activeIndexLetter = letter
                                if (letter != null) {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    if (shouldEmitWheelTick(now, lastIndexTickMs)) {
                                        lastIndexTickMs = now
                                        WheelTickPlayer.play(ctx)
                                    }
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    sectionPositions[letter]?.let { targetIndex ->
                                        scope.launch { listState.scrollToItem(targetIndex) }
                                    }
                                }
                            }
                        }
                    )
                }
                activeIndexLetter?.let { letter ->
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(theme.card).copy(alpha = 0.94f))
                            .border(1.dp, ProtoAccent, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(letter, color = ProtoAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (picking) SmoothButton({ previewBatch(tracks.filter { it.uri in selected }, true) }, Modifier.fillMaxWidth(),
                enabled = selected.isNotEmpty() && !deleting,
                accent = false,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8A80), contentColor = Color(0xFF1A0806))) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(SingAlarmIcons.Delete, stringResource(R.string.common_delete), Modifier.size(libraryIconSize))
                    Text("${selected.size}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
        }
    }

    menu?.let { original ->
        val track = tracks.firstOrNull { it.uri == original.uri }
        if (track != null) LibraryTrackMenu(track, { action ->
            menu = null
            when (action) {
                TrackMenuAction.DEFAULT -> {
                    if (TrackStatus.isReady(track.status)) {
                        scope.launch {
                            if (coordinator.selectDefault(track.uri)) {
                                defaultChanged(track.uri)
                            }
                        }
                    } else {
                        stop()
                        defaultDialogPanel = AnalysisPanel.PROGRESS
                        scope.launch { coordinator.startDefault(track.uri) }
                    }
                }
                TrackMenuAction.TRIAL -> {
                    stop()
                    val seconds = Prefs.shared(ctx).getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds)
                    RingActivity.preview(ctx, Alarm(ringUri = track.uri, singing = true, targetSeconds = seconds))
                }
                TrackMenuAction.RENAME -> if (!BuiltinRingtones.isBuiltinUri(track.uri)) renaming = track
                TrackMenuAction.CUT -> if (!BuiltinRingtones.isBuiltinUri(track.uri)) { stop(); rangeSource = track }
                TrackMenuAction.ANALYZE, TrackMenuAction.REANALYZE -> startAnalysis(track)
                TrackMenuAction.CANCEL_ANALYSIS -> scope.launch { AnalysisJobs.cancel(ctx, coordinator, track.uri) }
                TrackMenuAction.DELETE_ANALYSIS -> previewDeletion(track, false)
                TrackMenuAction.REMOVE -> previewDeletion(track, true)
            }
        }) { menu = null }
    }
    defaultDialogPanel?.let { panel ->
        val req = defaultReq
        if (req != null) {
            val targetTrack = tracks.firstOrNull { it.uri == req.uri }
            val targetName = targetTrack?.localizedName(ctx) ?: ringtoneDisplayName(ctx, req.uri, tracks)
            val currentDefaultName = ringtoneDisplayName(ctx, defaultUri, tracks)
            RingtoneAnalysisDialog(
                panel = panel,
                name = targetName,
                background = req.background,
                progress = progress[req.uri],
                detail = targetTrack?.detail.orEmpty(),
                show = { defaultDialogPanel = it },
                start = {
                    defaultDialogPanel = AnalysisPanel.PROGRESS
                    scope.launch { coordinator.startDefault(req.uri, retryId = req.id) }
                },
                cancel = {
                    defaultDialogPanel = null
                    scope.launch { coordinator.cancelDefault(req.id) }
                },
                use = {
                    defaultDialogPanel = null
                    scope.launch {
                        coordinator.confirmDefault(req.id)
                        defaultChanged(req.uri)
                    }
                },
                handoff = {
                    defaultDialogPanel = null
                    scope.launch { coordinator.backgroundDefault(req.id) }
                },
                currentDefault = currentDefaultName
            )
        }
    }
    renaming?.let { track ->
        var name by rememberSaveable(track.uri) { mutableStateOf(track.localizedName(ctx)) }
        SingAlarmDialog(stringResource(R.string.library_rename_title), emptyList(), body = {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                label = { Text(stringResource(R.string.library_clip_name_label)) }, singleLine = true)
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                SmoothTextButton({ renaming = null }, accent = false) { Text(stringResource(R.string.common_cancel)) }
                SmoothTextButton({
                    scope.launch { coordinator.renameTrack(track.uri, name); renaming = null }
                }, enabled = name.isNotBlank()) { Text(stringResource(R.string.common_save)) }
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
            val topColor = if (dimmed) Color(theme.muted).copy(alpha = 0.55f) else Color(theme.accent)
            val bottomColor = if (dimmed) Color(theme.muted).copy(alpha = 0.25f) else Color(theme.muted)
            drawRoundRect(
                Brush.verticalGradient(listOf(topColor, bottomColor)),
                androidx.compose.ui.geometry.Offset(i * 4.8.dp.toPx(), (size.height - height) / 2),
                androidx.compose.ui.geometry.Size(3.dp.toPx(), height),
                androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
            )
        }
    }
}

@Composable
private fun PinyinIndexBar(
    availableLetters: Set<String>,
    highlightedLetter: String?,
    draggingLetter: String?,
    modifier: Modifier = Modifier,
    onLetterChange: (String?) -> Unit
) {
    val theme = LocalAppTheme.current
    var barHeight by remember { mutableIntStateOf(0) }
    val letters = PINYIN_INDEX_LETTERS
    val dragging = draggingLetter != null
    val draggingIndex = if (dragging) letters.indexOf(draggingLetter) else -1
    fun letterAt(y: Float): String? {
        if (barHeight <= 0 || letters.isEmpty()) return null
        val index = ((y / barHeight) * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[index]
    }
    Column(
        modifier = modifier
            .width(16.dp)
            .fillMaxHeight()
            .padding(vertical = 8.dp)
            .onSizeChanged { barHeight = it.height }
            .pointerInput(letters) {
                detectTapGestures(
                    onPress = { offset ->
                        onLetterChange(letterAt(offset.y))
                        tryAwaitRelease()
                        onLetterChange(null)
                    }
                )
            }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> onLetterChange(letterAt(offset.y)) },
                    onVerticalDrag = { change, _ -> onLetterChange(letterAt(change.position.y)) },
                    onDragEnd = { onLetterChange(null) },
                    onDragCancel = { onLetterChange(null) }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        letters.forEachIndexed { index, letter ->
            val available = letter in availableLetters
            val highlighted = letter == highlightedLetter
            val targetSizeSp = when {
                dragging && index == draggingIndex -> 13f
                dragging && kotlin.math.abs(index - draggingIndex) == 1 -> 9.5f
                dragging -> 7f
                highlighted -> 9.5f
                else -> 8f
            }
            val fontSizeSp by animateFloatAsState(
                targetValue = targetSizeSp,
                animationSpec = tween(durationMillis = 120),
                label = "indexLetterSize"
            )
            val color by animateColorAsState(
                targetValue = when {
                    highlighted -> ProtoAccent
                    available -> Color(theme.foreground).copy(alpha = 0.86f)
                    else -> Color(theme.muted).copy(alpha = 0.42f)
                },
                animationSpec = tween(durationMillis = 120),
                label = "indexLetterColor"
            )
            Text(
                letter,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp + 1f).sp,
                fontWeight = if (highlighted) FontWeight.Bold else if (available) FontWeight.Medium else FontWeight.Normal,
                color = color
            )
        }
    }
}
