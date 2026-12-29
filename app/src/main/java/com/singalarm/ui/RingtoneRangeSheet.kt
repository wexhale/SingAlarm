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
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.singalarm.R
import com.singalarm.analysis.*
import com.singalarm.data.AlarmDao
import com.singalarm.data.Track
import com.singalarm.data.TrackStatus
import com.singalarm.data.localizedName
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun rangeAuditionStart(startMs: Long, endMs: Long, startHandle: Boolean): Long =
    if (startHandle) startMs else maxOf(startMs, endMs - 3_000L)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RingtoneRangeSheet(source: Track, dao: AlarmDao,
    dismiss: () -> Unit, complete: (Track, Boolean, Boolean) -> Unit) = key(source.uri) {
    val context = LocalContext.current
    val theme = LocalAppTheme.current
    var attempt by remember { mutableIntStateOf(0) }
    var duration by remember(source.durationMs, attempt) { mutableLongStateOf(source.durationMs) }
    var artist by remember { mutableStateOf(source.artist) }
    var cancelExport by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(source.durationMs, attempt) {
        if (source.durationMs <= 0) {
            val metadata = withContext(Dispatchers.IO) { readAudioMetadata(context, Uri.parse(source.uri)) }
            artist = artist.ifBlank { metadata.first }
            duration = metadata.second.takeIf { it > 0 } ?: -1
        }
    }
    Dialog(onDismissRequest = { cancelExport?.invoke() ?: dismiss() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalContentColor provides Color(theme.foreground)) {
            Column(
                Modifier.fillMaxSize().background(Color(theme.background)).systemBarsPadding().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when {
                    duration == 0L -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ProtoAccent)
                        }
                    }
                    duration < SHORT_AUDIO_MIN_MS -> {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
                        ) {
                            Text(
                                stringResource(if (duration < 0) R.string.range_unreadable_duration else R.string.range_too_short_half_sec),
                                color = Color(theme.muted)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SmoothTextButton(dismiss, accent = false) { Text(stringResource(R.string.common_cancel)) }
                                if (duration < 0) SmoothTextButton({ attempt++ }) { Text(stringResource(R.string.common_retry)) }
                            }
                        }
                    }
                    else -> RangeEditor(
                        source = source,
                        dao = dao,
                        duration = duration,
                        artist = artist,
                        dismiss = dismiss,
                        complete = complete,
                        onCancelHandlerChanged = { cancelExport = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RangeEditor(
    source: Track,
    dao: AlarmDao,
    duration: Long,
    artist: String,
    dismiss: () -> Unit,
    complete: (Track, Boolean, Boolean) -> Unit,
    onCancelHandlerChanged: ((() -> Unit)?) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val theme = LocalAppTheme.current
    val scope = rememberCoroutineScope()
    val initial = requireNotNull(defaultClipRange(duration))
    var start by rememberSaveable(duration) { mutableLongStateOf(initial.startMs) }
    var end by rememberSaveable(duration) { mutableLongStateOf(initial.endMs) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    var analyze by rememberSaveable { mutableStateOf(true) }
    val defaultName = defaultClipName(source.localizedName(context), start, end)
    val name = ClipName(edited)
    val preview = rememberRangePreview(source.uri, start, end)
    var busy by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var duplicateTrack by remember { mutableStateOf<Track?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var bars by remember { mutableStateOf(FloatArray(72) { .13f }) }
    DisposableEffect(busy, exportJob) {
        onCancelHandlerChanged(if (busy) ({ exportJob?.cancel() }) else null)
        onDispose { onCancelHandlerChanged(null) }
    }
    LaunchedEffect(source.uri) {
        try {
            bars = WaveformExtractor.extract(context, Uri.parse(source.uri))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = context.getString(R.string.range_waveform_failed) }
    }
    fun submit(shouldAnalyze: Boolean) {
        if (busy) return
        busy = true
        preview.stop()
        val from = start
        val to = end
        val title = name.confirmed(defaultName)
        exportJob = scope.launch {
            var exported: ClipExportResult? = null
            var accepted = false
            try {
                val existing = withContext(Dispatchers.IO) { dao.clipsForSource(source.uri) }
                val duplicate = findDuplicateClip(existing, from, to)
                if (duplicate != null) {
                    duplicateTrack = duplicate
                    return@launch
                }
                val job = currentCoroutineContext().job
                val track = withContext(Dispatchers.IO) {
                    val result = AudioClipper.export(context, source.uri, from, to) { !job.isActive }
                    exported = result
                    Track(
                        uri = result.uri,
                        name = title,
                        status = TrackStatus.UNANALYZED,
                        artist = artist,
                        durationMs = result.actualDurationMs,
                        sourceUri = source.uri,
                        clipStartMs = from,
                        clipEndMs = to
                    )
                }
                dao.putTrack(track)
                ensureActive()
                complete(track, shouldAnalyze, false)
                accepted = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = context.getString(R.string.range_export_failed) }
            finally {
                val result = exported
                if (!accepted && result != null) withContext(NonCancellable + Dispatchers.IO) {
                    dao.deleteTrack(result.uri)
                    result.file.delete()
                }
                exportJob = null
                busy = false
            }
        }
    }
    fun move(left: Boolean, value: Long) {
        if (left) start = clampStart(value, end, duration) else end = clampEnd(value, start, duration)
    }
    val displayedName = name.displayed(defaultName)
    val nameFocusRequester = remember { FocusRequester() }
    var nameFocused by remember { mutableStateOf(false) }
    val (spinTrigger, triggerSave) = rememberWindUpConfirm(onConfirm = { submit(analyze) })

    // 顶部栏：撑满整行的原地可编辑名称框（无左上角关闭按钮，系统返回退出）
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val pillBorder by animateColorAsState(
            targetValue = if (nameFocused) ProtoAccent else Color(theme.border),
            animationSpec = SmoothMotion.colorSpec(),
            label = "rangeNameBorder"
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .height(46.dp)
                .alpha(if (busy) 0.45f else 1f)
                .clip(CircleShape)
                .background(Color(theme.card))
                .border(1.dp, pillBorder, CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = !busy
                ) { nameFocusRequester.requestFocus() }
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val nameInputCd = stringResource(R.string.range_name_input_cd)
            BasicTextField(
                value = displayedName,
                onValueChange = { edited = it },
                enabled = !busy,
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(nameFocusRequester)
                    .onFocusChanged { nameFocused = it.isFocused }
                    .semantics { contentDescription = nameInputCd },
                textStyle = TextStyle(
                    color = Color(theme.foreground),
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontFeatureSettings = "tnum"
                ),
                cursorBrush = SolidColor(ProtoAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                decorationBox = { inner ->
                    if (displayedName.isEmpty()) {
                        Text(
                            text = defaultName,
                            color = Color(theme.muted).copy(alpha = 0.65f),
                            fontSize = 15.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    inner()
                }
            )
            if (nameFocused && displayedName.isNotEmpty() && !busy) {
                SmoothIconButton({ edited = "" }, Modifier.size(36.dp)) {
                    Icon(
                        imageVector = SingAlarmIcons.Clear,
                        contentDescription = stringResource(R.string.range_clear_name_cd),
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = NormalIconTint
                    )
                }
            } else {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = SingAlarmIcons.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = NormalIconTint
                    )
                }
            }
        }
    }

    // 主体内容
    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically)
    ) {
        if (initial.lockedFull) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(ProtoAccent.copy(alpha = 0.10f))
                    .border(1.dp, ProtoAccent.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(stringResource(R.string.range_short_full_badge), color = ProtoAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            text = formatClipTimestamp(end - start),
            color = Color(theme.foreground),
            style = TextStyle(
                fontSize = 48.sp,
                lineHeight = 54.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Normal,
                letterSpacing = 1.5.sp,
                fontFeatureSettings = "tnum"
            )
        )
        // 波形卡片
        val cardShape = RoundedCornerShape(18.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Color(theme.card))
                .border(1.dp, Color(theme.border), cardShape)
                .padding(horizontal = 10.dp, vertical = 12.dp)
        ) {
            RangeWaveform(
                bars = bars,
                duration = duration,
                start = start,
                end = end,
                cursor = if (preview.playing) preview.position else null,
                enabled = !busy && !initial.lockedFull,
                move = ::move
            ) { left ->
                preview.play(rangeAuditionStart(start, end, left))
            }
        }
        // 起止时间与纯图标微调区
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            RangeNudge(
                value = start,
                alignment = Alignment.Start,
                semanticPrefix = stringResource(R.string.range_start_time),
                enabled = !busy && !initial.lockedFull,
                clamp = { clampStart(it, end, duration) },
                move = { move(true, it) }
            )
            RangeNudge(
                value = end,
                alignment = Alignment.End,
                semanticPrefix = stringResource(R.string.range_end_time),
                enabled = !busy && !initial.lockedFull,
                clamp = { clampEnd(it, start, duration) },
                move = { move(false, it) }
            )
        }
        // 底部三键对称控制栏：左重置 / 中播放 / 右分析开关
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val resetEnabled = !busy && (start != initial.startMs || end != initial.endMs)
            RangeControlIconButton(
                icon = SingAlarmIcons.Refresh,
                contentDescription = stringResource(R.string.range_reset_cd),
                active = false,
                enabled = resetEnabled,
                onClick = { preview.stop(); start = initial.startMs; end = initial.endMs }
            )
            SmoothFilledIconButton(
                onClick = { if (preview.playing) preview.stop() else preview.play(start) },
                modifier = Modifier.size(72.dp),
                enabled = !busy,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = ProtoAccent,
                    contentColor = Color(theme.background)
                )
            ) {
                Icon(
                    imageVector = if (preview.playing) SingAlarmIcons.Pause else SingAlarmIcons.PlayArrow,
                    contentDescription = stringResource(if (preview.playing) R.string.range_pause_cd else R.string.range_play_cd),
                    modifier = Modifier.size(34.dp)
                )
            }
            RangeControlIconButton(
                icon = SingAlarmIcons.GraphicEq,
                contentDescription = stringResource(if (analyze) R.string.range_auto_analyze_on_cd else R.string.range_auto_analyze_off_cd),
                active = analyze,
                enabled = !busy,
                role = Role.Switch,
                onClick = { analyze = !analyze }
            )
        }
    }

    // 底部确认栏：固定在屏幕最底部右侧，62dp 3D 发条确认图标（与闹钟编辑页一致）
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 16.dp, top = 4.dp, bottom = 12.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        val saveInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(width = 84.dp, height = 74.dp)
                .clickable(
                    interactionSource = saveInteraction,
                    indication = null,
                    enabled = !busy,
                    role = Role.Button
                ) {
                    focusManager.clearFocus()
                    triggerSave()
                },
            contentAlignment = Alignment.Center
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp, color = ProtoAccent)
            } else {
                WindUpCheckIcon(
                    contentDescription = stringResource(if (analyze) R.string.range_save_and_analyze_cd else R.string.range_save_clip_cd),
                    modifier = Modifier.requiredSize(62.dp),
                    size = 62.dp,
                    spinTrigger = spinTrigger,
                    alpha = 1f
                )
            }
        }
    }

    duplicateTrack?.let { dup ->
        SingAlarmDialog(
            title = stringResource(R.string.range_duplicate_title),
            actions = listOf(
                DialogAction(stringResource(R.string.range_duplicate_use_existing)) {
                    duplicateTrack = null
                    complete(dup, analyze, true)
                },
                DialogAction(stringResource(R.string.range_duplicate_keep_editing)) { duplicateTrack = null }
            ),
            body = {
                Text(
                    text = dup.localizedName(context),
                    modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
                    color = Color(theme.muted),
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        ) { duplicateTrack = null }
    }
    error?.let { message -> SingAlarmDialog(message, listOf(DialogAction(stringResource(R.string.common_ok)) { error = null })) { error = null } }
}

@Composable
private fun RangeControlIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    enabled: Boolean,
    role: Role = Role.Button,
    onClick: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(14.dp)
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (active) ProtoAccent.copy(alpha = 0.14f) else Color(theme.border).copy(alpha = 0.55f),
        animationSpec = SmoothMotion.colorSpec(),
        label = "rangeCtrlBg"
    )
    val stroke by animateColorAsState(
        targetValue = if (active) ProtoAccent.copy(alpha = 0.34f) else Color(theme.border),
        animationSpec = SmoothMotion.colorSpec(),
        label = "rangeCtrlBorder"
    )
    val tint by animateColorAsState(
        targetValue = if (active) ProtoAccent else NormalIconTint,
        animationSpec = SmoothMotion.colorSpec(),
        label = "rangeCtrlTint"
    )
    Box(
        modifier = Modifier
            .size(54.dp)
            .alpha(if (enabled) 1f else 0.32f)
            .smoothPressSurface(
                interactionSource = interaction,
                shape = shape,
                accent = active,
                enabled = enabled
            )
            .clip(shape)
            .background(bg)
            .border(1.dp, stroke, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, Modifier.size(SingAlarmIconSize.Large), tint = tint)
    }
}

@Composable
private fun RangeNudge(
    value: Long,
    alignment: Alignment.Horizontal,
    semanticPrefix: String,
    enabled: Boolean,
    clamp: (Long) -> Long,
    move: (Long) -> Unit
) {
    val theme = LocalAppTheme.current
    val btnShape = RoundedCornerShape(10.dp)
    Column(horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = formatClipTimestamp(value),
            color = Color(theme.muted),
            style = TextStyle(
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum"
            )
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (step in listOf(-1000L, 1000L)) {
                val next = clamp(value + step)
                val canStep = enabled && next != value
                val interaction = remember { MutableInteractionSource() }
                val icon = if (step < 0) SingAlarmIcons.Remove else SingAlarmIcons.Add
                val desc = stringResource(if (step < 0) R.string.range_nudge_minus_1s_cd else R.string.range_nudge_plus_1s_cd, semanticPrefix)
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 40.dp)
                        .alpha(if (canStep) 1f else 0.30f)
                        .smoothPressSurface(
                            interactionSource = interaction,
                            shape = btnShape,
                            accent = false,
                            enabled = canStep
                        )
                        .clip(btnShape)
                        .background(Color(theme.card))
                        .border(1.dp, Color(theme.border), btnShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = canStep,
                            role = Role.Button
                        ) { move(next) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, desc, Modifier.size(SingAlarmIconSize.Medium), tint = Color(theme.foreground))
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
    Canvas(Modifier.fillMaxWidth().height(156.dp).clip(RoundedCornerShape(12.dp))
        .pointerInput(enabled, duration) {
            if (!enabled) return@pointerInput
            var left = false
            var grabbed = false
            val inset = 6.dp.toPx()
            val span = (size.width - 2 * inset).coerceAtLeast(1f)
            fun x(ms: Long) = inset + span * (ms.toDouble() / duration).toFloat()
            detectHorizontalDragGestures(onDragStart = { down ->
                val dl = abs(down.x - x(latestStart))
                val dr = abs(down.x - x(latestEnd))
                left = dl <= dr
                grabbed = minOf(dl, dr) <= 24.dp.toPx()
                if (grabbed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }, onDragEnd = { if (grabbed) finish(left) }) { change, _ ->
                if (grabbed) update(left, (((change.position.x - inset) / span) * duration.toDouble()).roundToLong())
            }
        }) {
        val inset = 6.dp.toPx()
        val handleWidth = 2 * inset
        val span = (size.width - handleWidth).coerceAtLeast(1f)
        fun x(ms: Long) = inset + span * (ms.toDouble() / duration).toFloat()
        val l = x(start)
        val r = x(end)
        drawRect(muted.copy(alpha = .08f), size = Size(l, size.height))
        drawRect(muted.copy(alpha = .08f), Offset(r, 0f), Size(size.width - r, size.height))
        bars.forEachIndexed { i, height ->
            val barX = inset + span * (i + .5f) / bars.size
            val radius = size.height * (.05f + .35f * height)
            drawLine(if (barX in l..r) accent else muted.copy(alpha = .28f),
                Offset(barX, center.y - radius), Offset(barX, center.y + radius),
                (span / bars.size * .52f).coerceAtLeast(1.8.dp.toPx()), StrokeCap.Round)
        }
        val railHalf = 0.75.dp.toPx()
        for (y in listOf(railHalf, size.height - railHalf)) {
            drawLine(accent, Offset(l, y), Offset(r, y), 1.5.dp.toPx())
        }
        val outerR = CornerRadius(6.dp.toPx())
        val innerR = CornerRadius(2.dp.toPx())
        listOf(l to true, r to false).forEach { (handle, isLeft) ->
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = handle - inset,
                        top = 0f,
                        right = handle + inset,
                        bottom = size.height,
                        topLeftCornerRadius = if (isLeft) outerR else innerR,
                        bottomLeftCornerRadius = if (isLeft) outerR else innerR,
                        topRightCornerRadius = if (isLeft) innerR else outerR,
                        bottomRightCornerRadius = if (isLeft) innerR else outerR
                    )
                )
            }
            drawPath(path, accent)
            drawLine(
                Color(theme.background),
                Offset(handle, center.y - 9.dp.toPx()),
                Offset(handle, center.y + 9.dp.toPx()),
                1.8.dp.toPx(),
                StrokeCap.Round
            )
        }
        cursor?.let {
            val px = x(it.coerceIn(start, end))
            drawLine(Color(theme.foreground), Offset(px, 2.dp.toPx()), Offset(px, size.height - 2.dp.toPx()), 1.8.dp.toPx())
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
            Toast.makeText(context, context.getString(R.string.range_preview_failed_toast), Toast.LENGTH_SHORT).show()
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
