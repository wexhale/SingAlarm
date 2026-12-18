package com.singalarm.ui

import android.content.Context
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.media.MediaPlayer
import android.media.AudioAttributes
import android.widget.Toast
import com.singalarm.system.RingSessionBus
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.singalarm.analysis.*
import com.singalarm.data.AlarmDao
import com.singalarm.data.Track
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun rangeAuditionStart(startMs: Long, endMs: Long, startHandle: Boolean): Long =
    if (startHandle) startMs else maxOf(startMs, endMs - 3_000L)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RingtoneRangeSheet(source: Track, dao: AlarmDao, clipOnlyAllowed: Boolean,
    dismiss: () -> Unit, complete: (Track, Boolean, Boolean) -> Unit) = key(source.uri) {
    val context = LocalContext.current
    val theme = LocalAppTheme.current
    var attempt by remember { mutableIntStateOf(0) }
    var duration by remember(source.durationMs, attempt) { mutableLongStateOf(source.durationMs) }
    var artist by remember { mutableStateOf(source.artist) }
    LaunchedEffect(source.durationMs, attempt) {
        if (source.durationMs <= 0) {
            val metadata = withContext(Dispatchers.IO) { readAudioMetadata(context, Uri.parse(source.uri)) }
            artist = artist.ifBlank { metadata.first }
            duration = metadata.second.takeIf { it > 0 } ?: -1
        }
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalContentColor provides Color(theme.foreground)) {
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(theme.card),
                Color(theme.background)))).systemBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(52.dp)) {
                    SmoothIconButton(dismiss, Modifier.align(Alignment.CenterStart)) { Icon(Icons.Default.Close, "关闭") }
                    Text("选择铃声范围", Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                when {
                    duration == 0L -> CircularProgressIndicator(color = ProtoAccent)
                    duration < SHORT_AUDIO_MIN_MS -> {
                        Text(if (duration < 0) "无法读取音频时长，请检查文件或访问权限" else "音频不足半秒，无法裁剪")
                        Row {
                            SmoothTextButton(dismiss, accent = false) { Text("取消") }
                            if (duration < 0) SmoothTextButton({ attempt++ }) { Text("重试") }
                        }
                    }
                    else -> RangeEditor(source, dao, duration, artist, clipOnlyAllowed, dismiss, complete)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RangeEditor(source: Track, dao: AlarmDao, duration: Long, artist: String, clipOnly: Boolean,
    dismiss: () -> Unit, complete: (Track, Boolean, Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = requireNotNull(defaultClipRange(duration))
    var start by rememberSaveable(duration) { mutableLongStateOf(initial.startMs) }
    var end by rememberSaveable(duration) { mutableLongStateOf(initial.endMs) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    val defaultName = defaultClipName(source.name, start, end)
    val name = ClipName(edited)
    val preview = rememberRangePreview(source.uri, start, end)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf<Track?>(null) }
    var analyzeDuplicate by remember { mutableStateOf(false) }
    var bars by remember { mutableStateOf(FloatArray(72) { .13f }) }
    LaunchedEffect(source.uri) {
        try {
            bars = WaveformExtractor.extract(context, Uri.parse(source.uri))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "无法读取波形，请检查音频文件或访问权限" }
    }
    fun submit(analyze: Boolean, force: Boolean = false) {
        if (busy) return
        busy = true
        preview.stop()
        val from = start
        val to = end
        val title = name.confirmed(defaultName)
        scope.launch {
            var exported: ClipExportResult? = null
            var accepted = false
            try {
                val existing = if (force) null else findDuplicateClip(dao.clipsForSource(source.uri), from, to)
                if (existing != null) {
                    analyzeDuplicate = analyze
                    duplicate = existing
                } else {
                    val job = currentCoroutineContext().job
                    val track = withContext(Dispatchers.IO) {
                        val result = AudioClipper.export(context, source.uri, from, to) { !job.isActive }
                        exported = result
                        Track(result.uri, title, "未分析", artist = artist, durationMs = result.actualDurationMs,
                            sourceUri = source.uri, clipStartMs = from, clipEndMs = to)
                    }
                    dao.putTrack(track)
                    ensureActive()
                    complete(track, analyze, true)
                    accepted = true
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "裁剪失败，请检查音频文件、访问权限及存储空间后重试" }
            finally {
                val result = exported
                if (!accepted && result != null) withContext(NonCancellable + Dispatchers.IO) {
                    dao.deleteTrack(result.uri)
                    result.file.delete()
                }
                busy = false
            }
        }
    }
    fun move(left: Boolean, value: Long) {
        if (left) start = clampStart(value, end, duration) else end = clampEnd(value, start, duration)
    }
    var rename by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Text(if (clipOnly) "选定想用作闹钟的音乐片段" else "先选定铃声范围，再提取跟唱旋律",
            color = Color(LocalAppTheme.current.muted))
        if (initial.lockedFull) Text("音频不足 5 秒，将使用整首", color = ProtoAccent)
        Text(formatClipTimestamp(end - start), fontSize = 44.sp, fontFamily = FontFamily.Monospace)
        Text("已选时长 · ${name.confirmed(defaultName)}", color = Color(LocalAppTheme.current.muted),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        RangeWaveform(bars, duration, start, end, if (preview.playing) preview.position else null,
            !busy && !initial.lockedFull, ::move) { left ->
            preview.play(rangeAuditionStart(start, end, left))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            RangeNudge("开始", start, Alignment.Start, !busy, { clampStart(it, end, duration) }) { move(true, it) }
            RangeNudge("结束", end, Alignment.End, !busy, { clampEnd(it, start, duration) }) { move(false, it) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmoothTextButton({ preview.stop(); start = initial.startMs; end = initial.endMs },
                modifier = Modifier.weight(1f),
                enabled = !busy && (start != initial.startMs || end != initial.endMs)) {
                Text(if (duration > MAX_CLIP_MS) "重置范围" else "重置整首")
            }
            SmoothFilledIconButton({ if (preview.playing) preview.stop() else preview.play(start) },
                Modifier.size(64.dp), enabled = !busy, colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = ProtoAccent, contentColor = Color(LocalAppTheme.current.background))) {
                Icon(if (preview.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (preview.playing) "暂停" else "试听")
            }
            SmoothTextButton({ rename = true }, Modifier.weight(1f), enabled = !busy) { Text("名称") }
        }
    }
    if (rename) {
        var draft by rememberSaveable { mutableStateOf(name.displayed(defaultName)) }
        AlertDialog(onDismissRequest = { rename = false }, title = { Text("片段名称") },
            text = { OutlinedTextField(draft, { draft = it }, singleLine = true,
                trailingIcon = { SmoothIconButton({ draft = "" }) { Icon(Icons.Default.Close, "清除名称") } }) },
            confirmButton = { SmoothTextButton({ edited = draft.trim().ifEmpty { null }; rename = false }) { Text("确定") } },
            dismissButton = { SmoothTextButton({ rename = false }, accent = false) { Text("取消") } })
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmoothOutlinedButton({ if (clipOnly && !busy) submit(false) else dismiss() }, Modifier.weight(1f)) {
            Text(if (busy) "取消导出" else if (clipOnly) "仅裁剪使用" else "取消")
        }
        SmoothButton({ submit(true) }, Modifier.weight(1f), enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = ProtoAccent, contentColor = Color(LocalAppTheme.current.background))) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else {
                Icon(Icons.Default.ContentCut, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("裁剪并分析")
            }
        }
    }
    duplicate?.let { existing ->
        SingAlarmDialog("已存在相同时段的片段《${existing.name}》", listOf(
            DialogAction("直接使用") { duplicate = null; complete(existing, analyzeDuplicate, false) },
            DialogAction("另存新片段") { duplicate = null; submit(analyzeDuplicate, true) }
        )) { duplicate = null }
    }
    error?.let { message -> SingAlarmDialog(message, listOf(DialogAction("确定") { error = null })) { error = null } }
}

@Composable
private fun RangeNudge(label: String, value: Long, alignment: Alignment.Horizontal, enabled: Boolean,
    clamp: (Long) -> Long, move: (Long) -> Unit) {
    Column(horizontalAlignment = alignment) {
        Text("$label " + formatClipTimestamp(value), style = MaterialTheme.typography.labelMedium)
        Row {
            for (step in listOf(-1000L, 1000L)) {
                val next = clamp(value + step)
                SmoothTextButton({ move(next) }, enabled = enabled && next != value,
                    contentPadding = PaddingValues(0.dp), modifier = Modifier.width(44.dp)) {
                    Text(if (step < 0) "−1s" else "+1s")
                }
            }
        }
    }
}

@Composable
private fun RangeWaveform(bars: FloatArray, duration: Long, start: Long, end: Long, cursor: Long?,
    enabled: Boolean, move: (Boolean, Long) -> Unit, audition: (Boolean) -> Unit) {
    val accent = ProtoAccent
    val theme = LocalAppTheme.current
    val muted = Color(theme.muted)
    val haptics = LocalHapticFeedback.current
    val latestStart by rememberUpdatedState(start)
    val latestEnd by rememberUpdatedState(end)
    val update by rememberUpdatedState(move)
    val finish by rememberUpdatedState(audition)
    Canvas(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp))
        .background(Color(theme.foreground).copy(alpha = .07f)).pointerInput(enabled, duration) {
            if (!enabled) return@pointerInput
            var left = false
            var grabbed = false
            val inset = 9.dp.toPx()
            val span = (size.width - 2 * inset).coerceAtLeast(1f)
            fun x(ms: Long) = inset + span * (ms.toDouble() / duration).toFloat()
            detectHorizontalDragGestures(onDragStart = { down ->
                val dl = abs(down.x - x(latestStart))
                val dr = abs(down.x - x(latestEnd))
                left = dl <= dr
                grabbed = minOf(dl, dr) <= 22.dp.toPx()
                if (grabbed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }, onDragEnd = { if (grabbed) finish(left) }) { change, _ ->
                if (grabbed) update(left, (((change.position.x - inset) / span) * duration.toDouble()).roundToLong())
            }
        }) {
        val inset = 9.dp.toPx()
        val span = size.width - 2 * inset
        fun x(ms: Long) = inset + span * (ms.toDouble() / duration).toFloat()
        val l = x(start)
        val r = x(end)
        drawRect(muted.copy(alpha = .12f), size = Size(l, size.height))
        drawRect(muted.copy(alpha = .12f), Offset(r, 0f), Size(size.width - r, size.height))
        bars.forEachIndexed { i, height ->
            val barX = inset + span * (i + .5f) / bars.size
            val radius = size.height * (.04f + .36f * height)
            drawLine(if (barX in l..r) accent else muted.copy(alpha = .35f),
                Offset(barX, center.y - radius), Offset(barX, center.y + radius),
                span / bars.size * .55f, StrokeCap.Round)
        }
        for (y in listOf(1.dp.toPx(), size.height - 1.dp.toPx())) {
            drawLine(accent, Offset(l, y), Offset(r, y), 2.dp.toPx())
        }
        for (handle in listOf(l, r)) {
            drawRect(accent, Offset(handle - inset, 0f), Size(2 * inset, size.height))
            drawLine(Color(theme.background), Offset(handle, center.y - 9.dp.toPx()),
                Offset(handle, center.y + 9.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
        cursor?.let { val px = x(it.coerceIn(start, end))
            drawLine(Color(theme.foreground), Offset(px, 0f), Offset(px, size.height), 2.dp.toPx())
        }
    }
}

private class RangePreview(private val context: Context, private val uri: String) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null
    private var player: MediaPlayer? = null
    private var prepared = false
    private var seeking = false
    private var target = 0L
    private var sent = 0L
    var start = 0L
    var end = 0L
    var playing by mutableStateOf(false)
        private set
    var position by mutableStateOf(0L)
        private set

    fun stop() {
        playing = false
        prepared = false
        seeking = false
        val old = player
        player = null
        old?.release()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun seek(p: MediaPlayer) {
        if (!prepared || seeking) return
        seeking = true
        sent = target
        if (p.isPlaying) p.pause()
        p.seekTo(sent, MediaPlayer.SEEK_CLOSEST)
    }

    fun play(from: Long) {
        if (RingSessionBus.activeSession.value != null) {
            stop()
            return
        }
        position = from
        target = from
        try {
            player?.let {
                seek(it)
                return
            }
            val p = MediaPlayer()
            player = p
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { if (it < 0 && player === p) stop() }.build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                stop()
                return
            }
            focus = request
            p.setAudioAttributes(attributes)
            p.setDataSource(context, android.net.Uri.parse(uri))
            p.setOnErrorListener { failed, _, _ ->
                if (player === failed) stop()
                true
            }
            p.setOnPreparedListener {
                if (player === it) {
                    prepared = true
                    seek(it)
                }
            }
            p.setOnSeekCompleteListener {
                if (player === it) {
                    seeking = false
                    if (RingSessionBus.activeSession.value != null) stop()
                    else if (target != sent) seek(it)
                    else it.start()
                }
            }
            p.setOnCompletionListener { if (player === it) play(start) }
            playing = true
            p.prepareAsync()
        } catch (_: Exception) {
            stop()
            Toast.makeText(context, "无法试听此音频", Toast.LENGTH_SHORT).show()
        }
    }

    fun tick() {
        val p = player ?: return
        if (prepared && !seeking && p.isPlaying) {
            position = p.currentPosition.toLong()
            if (position < start || position >= end) play(start)
        }
    }
}

@Composable
private fun rememberRangePreview(uri: String, startMs: Long, endMs: Long): RangePreview {
    val context = LocalContext.current
    val preview = remember(context, uri) { RangePreview(context, uri) }
    SideEffect {
        preview.start = startMs
        preview.end = endMs
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(preview, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) preview.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            preview.stop()
        }
    }
    LaunchedEffect(preview) {
        RingSessionBus.activeSession.collect { if (it != null) preview.stop() }
    }
    LaunchedEffect(preview, preview.playing) {
        while (preview.playing) {
            preview.tick()
            delay(20)
        }
    }
    return preview
}
