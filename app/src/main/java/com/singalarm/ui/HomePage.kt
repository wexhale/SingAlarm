package com.singalarm.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import android.content.SharedPreferences
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.system.OccurrenceCalculator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

internal val ProtoBackground: Color @Composable get() = Color(LocalAppTheme.current.background)
internal val ProtoAccent: Color @Composable get() = Color(LocalAppTheme.current.accent)
private val muted: Color @Composable get() = Color(LocalAppTheme.current.muted)
private val foreground: Color @Composable get() = Color(LocalAppTheme.current.foreground)
private val panel: Color @Composable get() = Color(LocalAppTheme.current.card)
private val line: Color @Composable get() = Color(LocalAppTheme.current.border)

@Composable
internal fun AppHeader(
    page: String,
    side: Dp,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean = true,
    editorCountdown: String? = null,
    action: @Composable () -> Unit = {}
){
    val theme = LocalAppTheme.current
    if (page == "预览") {
        Row(Modifier.fillMaxWidth().background(Color(0xff0e1414)).height(60.dp).padding(horizontal=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            SmoothIconButton(onClick=onBack) { Icon(Icons.Outlined.ChevronLeft,"返回",tint=Color.White) }
            Text(page,color=Color(0xffedf4f1),fontSize=23.sp,fontWeight=FontWeight.Bold)
        }
        HorizontalDivider(color=Color(0xff34403d))
        return
    }
    if (page == "权限管理") {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SmoothIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.ChevronLeft, "返回", tint = muted)
            }
            Text(page, color = foreground, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        HorizontalDivider(color = Color(theme.border).copy(alpha = 0.6f))
        return
    }
    val root=page=="闹钟" || page=="设置"
    val editor=page=="新增闹钟" || page=="编辑闹钟"
    if (root) {
        Row(
            Modifier.fillMaxWidth().padding(start = side, end = side, top = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(page, color = foreground, fontSize = 28.sp, lineHeight = 35.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(
                    painter = painterResource(R.drawable.brand_header_icon),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Text("SingAlarm", fontSize = 14.sp, lineHeight = 21.sp, color = ProtoAccent, fontWeight = FontWeight.Bold)
            }
        }
    } else if (editor) {
        EditorHeader(
            side = side,
            countdown = editorCountdown,
            saveEnabled = saveEnabled,
            onBack = onBack,
            onSave = onSave
        )
    } else {
        Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal=20.dp)){
            SmoothIconButton(onClick=onBack,Modifier.align(Alignment.CenterStart).size(44.dp)){
                Icon(Icons.Outlined.ChevronLeft,"返回",Modifier.size(30.dp),tint=muted)
            }
            Text(page,Modifier.align(Alignment.CenterStart).padding(start=58.dp),
                color=foreground,fontWeight=FontWeight.Bold,fontSize=23.sp)
            Box(Modifier.align(Alignment.CenterEnd)){action()}
            if(page=="重复") SmoothIconButton(onClick=onSave,Modifier.align(Alignment.CenterEnd).size(44.dp),enabled=saveEnabled,accent=true){
                Icon(Icons.Outlined.Check,"保存重复设置",tint=muted.copy(alpha=if(saveEnabled)1f else .38f))
            }
        }
        HorizontalDivider(color=line)
    }
}

@Composable
private fun EditorHeader(
    side: Dp,
    countdown: String?,
    saveEnabled: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit
) {
    val theme = LocalAppTheme.current
    val editorSide = if (side <= 16.dp) 24.dp else 28.dp
    val btnShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = editorSide - 3.dp, end = editorSide - 3.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val backInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clickable(
                    interactionSource = backInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onBack
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .smoothPressSurface(
                        interactionSource = backInteraction,
                        shape = btnShape,
                        accent = false
                    )
                    .size(38.dp)
                    .clip(btnShape)
                    .background(Color(theme.border).copy(alpha = 0.55f))
                    .border(1.dp, Color(theme.border), btnShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Close, "返回", Modifier.size(19.dp), tint = muted)
            }
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(Color(theme.card))
                    .border(1.dp, Color(theme.border), CircleShape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (countdown != null) {
                    Spacer(Modifier.size(6.dp).background(ProtoAccent, CircleShape))
                }
                Text(
                    text = countdown ?: "请选择响铃时间",
                    color = muted,
                    style = androidx.compose.ui.text.TextStyle(
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val saveInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clickable(
                    interactionSource = saveInteraction,
                    indication = null,
                    enabled = saveEnabled,
                    role = Role.Button,
                    onClick = onSave
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .smoothPressSurface(
                        interactionSource = saveInteraction,
                        shape = btnShape,
                        accent = true,
                        enabled = saveEnabled
                    )
                    .size(38.dp)
                    .alpha(if (saveEnabled) 1f else 0.38f)
                    .clip(btnShape)
                    .background(ProtoAccent.copy(alpha = 0.14f))
                    .border(1.dp, ProtoAccent.copy(alpha = 0.34f), btnShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Check, "保存闹钟", Modifier.size(19.dp), tint = ProtoAccent)
            }
        }
    }
}

@Composable
internal fun AppNav(page: String, select: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(ProtoBackground)
            .padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf("闹钟" to Icons.Outlined.Alarm, "设置" to Icons.Outlined.Settings).forEach { (label, icon) ->
            val selected = page == label
            val interactionSource = remember { MutableInteractionSource() }
            val bgColor by animateColorAsState(
                targetValue = if (selected) panel else Color.Transparent,
                animationSpec = SmoothMotion.colorSpec(),
                label = "navBg"
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) ProtoAccent else muted,
                animationSpec = SmoothMotion.colorSpec(),
                label = "navTint"
            )
            Box(
                Modifier.weight(1f).height(54.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(bgColor)
                    .selectable(
                        selected = selected,
                        interactionSource = interactionSource,
                        indication = rememberSmoothIndication(accent = selected),
                        role = Role.Tab,
                        onClick = { select(label) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, label, Modifier.size(24.dp), tint = iconTint)
            }
        }
    }
}

internal fun Alarm.nextOccurrence(after: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
    OccurrenceCalculator(hour, minute, repeat, weekdays, interval, anchorDay, zone, skipAt).next(after)

private val CLIP_RANGE_SUFFIX = Regex("""[•·]\s*\d{2}:\d{2}\s*-\s*\d{2}:\d{2}$""")
private const val HOME_FAB_DOCK_LEFT_KEY = "home_add_fab_dock_left"
private const val HOME_FAB_Y_FRACTION_KEY = "home_add_fab_y_fraction"

internal fun formatCompactCountdown(minutes: Long): String {
    val clamped = minutes.coerceAtLeast(1L)
    val h = clamped / 60
    val m = clamped % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

internal fun homeRingtoneLabel(rawName: String): String =
    rawName.replace(CLIP_RANGE_SUFFIX, "").trim()

internal fun alarmWeekdayMask(alarm: Alarm): Int? = when (alarm.repeat) {
    "工作日" -> 0b0011111
    "自定义" -> alarm.weekdays
    else -> null
}

internal data class FloatingAddBallPosition(
    val dockLeft: Boolean = false,
    val yFraction: Float = 1f
) {
    companion object {
        fun snap(
            centerX: Float,
            topY: Float,
            stageWidth: Float,
            stageHeight: Float,
            ballSizePx: Float,
            marginPx: Float
        ): FloatingAddBallPosition {
            val dockLeft = centerX < stageWidth / 2f
            val minY = marginPx
            val maxY = (stageHeight - ballSizePx - marginPx).coerceAtLeast(minY)
            val fraction = if (maxY > minY) ((topY - minY) / (maxY - minY)).coerceIn(0f, 1f) else 1f
            return FloatingAddBallPosition(dockLeft = dockLeft, yFraction = fraction)
        }

        fun read(prefs: SharedPreferences): FloatingAddBallPosition = FloatingAddBallPosition(
            dockLeft = prefs.getBoolean(HOME_FAB_DOCK_LEFT_KEY, false),
            yFraction = prefs.getFloat(HOME_FAB_Y_FRACTION_KEY, 1f).coerceIn(0f, 1f)
        )
    }

    fun write(prefs: SharedPreferences) {
        prefs.edit()
            .putBoolean(HOME_FAB_DOCK_LEFT_KEY, dockLeft)
            .putFloat(HOME_FAB_Y_FRACTION_KEY, yFraction.coerceIn(0f, 1f))
            .apply()
    }
}

@Composable
internal fun DraggableAddAlarmBall(
    prefs: SharedPreferences,
    stageWidth: Dp,
    stageHeight: Dp,
    onClick: () -> Unit
) {
    val theme = LocalAppTheme.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val ballSize = 54.dp
    val margin = 16.dp
    val ballSizePx = with(density) { ballSize.toPx() }
    val marginPx = with(density) { margin.toPx() }
    val stageWidthPx = with(density) { stageWidth.toPx() }
    val stageHeightPx = with(density) { stageHeight.toPx() }
    val minX = marginPx
    val maxX = (stageWidthPx - ballSizePx - marginPx).coerceAtLeast(minX)
    val minY = marginPx
    val maxY = (stageHeightPx - ballSizePx - marginPx).coerceAtLeast(minY)

    var saved by remember(prefs) { mutableStateOf(FloatingAddBallPosition.read(prefs)) }
    val offsetX = remember { Animatable(if (saved.dockLeft) minX else maxX) }
    val offsetY = remember { Animatable(minY + saved.yFraction * (maxY - minY)) }
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(stageWidthPx, stageHeightPx, saved) {
        if (!dragging) {
            offsetX.snapTo(if (saved.dockLeft) minX else maxX)
            offsetY.snapTo(minY + saved.yFraction * (maxY - minY))
        }
    }

    val fabInteraction = remember { MutableInteractionSource() }
    val scale by animateFloatAsState(
        targetValue = if (dragging) 1.08f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "fabScale"
    )

    Box(
        modifier = Modifier
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
            .size(ballSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (dragging) 14.dp else 10.dp,
                shape = CircleShape,
                ambientColor = ProtoAccent.copy(alpha = 0.35f),
                spotColor = ProtoAccent.copy(alpha = 0.45f)
            )
            .clip(CircleShape)
            .background(ProtoAccent)
            .semantics {
                contentDescription = "新增闹钟"
                role = Role.Button
            }
            .clickable(
                interactionSource = fabInteraction,
                indication = rememberSmoothIndication(accent = false),
                onClick = onClick
            )
            .pointerInput(stageWidthPx, stageHeightPx) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            offsetX.snapTo((offsetX.value + dragAmount.x).coerceIn(minX, maxX))
                            offsetY.snapTo((offsetY.value + dragAmount.y).coerceIn(minY, maxY))
                        }
                    },
                    onDragEnd = {
                        dragging = false
                        val snapped = FloatingAddBallPosition.snap(
                            centerX = offsetX.value + ballSizePx / 2f,
                            topY = offsetY.value,
                            stageWidth = stageWidthPx,
                            stageHeight = stageHeightPx,
                            ballSizePx = ballSizePx,
                            marginPx = marginPx
                        )
                        saved = snapped
                        snapped.write(prefs)
                        val targetX = if (snapped.dockLeft) minX else maxX
                        scope.launch {
                            offsetX.animateTo(
                                targetValue = targetX,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        val targetX = if (saved.dockLeft) minX else maxX
                        val targetY = minY + saved.yFraction * (maxY - minY)
                        scope.launch {
                            offsetX.animateTo(targetX)
                            offsetY.animateTo(targetY)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = Color(theme.background)
        )
    }
}

@Composable
private fun WeekdayDots(mask: Int, enabled: Boolean) {
    val theme = LocalAppTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (i in 0 until 7) {
            val active = (mask and (1 shl i)) != 0
            val dotColor by animateColorAsState(
                targetValue = when {
                    active && enabled -> ProtoAccent
                    active -> muted
                    else -> Color(theme.border).copy(alpha = 0.65f)
                },
                animationSpec = SmoothMotion.colorSpec(),
                label = "weekdayDot$i"
            )
            Spacer(
                Modifier
                    .size(if (active) 6.dp else 4.dp)
                    .background(
                        color = dotColor,
                        shape = CircleShape
                    )
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomePage(alarms:List<Alarm>,tracks:List<Track>,edit:(Alarm)->Unit,toggle:(Alarm)->Unit,delete:(Alarm)->Unit){
    val theme = LocalAppTheme.current
    val haptic=LocalHapticFeedback.current
    val now by produceState(System.currentTimeMillis()){while(true){value=System.currentTimeMillis();delay(15000)}}
    val next=alarms.filter{it.enabled}.mapNotNull{it.nextOccurrence(now)}.minOrNull()
    val date=next?.let{Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())}
    val minutes=next?.let{ceil((it-now)/60000.0).toLong()}?:0
    val heroShape=RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().clip(heroShape).background(Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientMiddle),Color(theme.gradientEnd))))
        .border(1.dp,Color(theme.border),heroShape)){
        Canvas(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.29f).height(70.dp)){
            val heights=intArrayOf(12,19,29,22,16,31,44,58,47,34,25,33,48,39,27,18,23,34,28,17,10)
            val count=heights.size
            val gap=3.dp.toPx(); val w=((size.width-gap*(count-1))/count).coerceAtLeast(1f)
            val barAlpha = if (next != null) .4f else .14f
            for(i in 0 until count){
                val h=heights[i].dp.toPx()
                drawRoundRect(Brush.verticalGradient(listOf(Color(theme.accent),Color(theme.muted))),Offset(i*(w+gap),(size.height-h)/2),
                    Size(w,h),CornerRadius(w/2),alpha=barAlpha)
            }
        }
        Column(Modifier.padding(24.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Spacer(
                    Modifier
                        .size(7.dp)
                        .background(if (next != null) ProtoAccent else muted.copy(alpha = 0.45f), CircleShape)
                )
                Text(
                    "下一次响铃",
                    fontSize = 13.sp,
                    color = if (next != null) Color(theme.accent) else muted.copy(alpha = 0.65f)
                )
            }
            Text(
                text = date?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "--:--",
                modifier = Modifier.padding(vertical = 4.dp),
                style = TextStyle(
                    fontSize = 62.sp,
                    lineHeight = 70.sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"
                ),
                color = if (next != null) foreground else muted
            )
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (next != null) {
                    Icon(
                        imageVector = Icons.Outlined.HourglassEmpty,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = ProtoAccent
                    )
                    Text(
                        text = formatCompactCountdown(minutes),
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ProtoAccent
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.AlarmOff,
                        contentDescription = "暂无已开启的闹钟",
                        modifier = Modifier.size(16.dp),
                        tint = muted.copy(alpha = 0.65f)
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    var deleting by remember{mutableStateOf(false)}
    androidx.activity.compose.BackHandler(deleting){deleting=false}
    val groups=alarms.groupBy{it.label}
    val named=groups.keys.filter{it.isNotBlank()}
    (named+"").forEach{label->
        val items=groups[label].orEmpty()
        if(named.isNotEmpty() && items.isNotEmpty())Text(label.ifEmpty{"其他"},Modifier.padding(bottom=8.dp),color=muted,fontSize=14.sp)
        items.forEach{a->
            val shape=RoundedCornerShape(16.dp)
            val weekMask = alarmWeekdayMask(a)
            val hasRuleBadge = a.pendingPermission || a.repeat == "每天" || a.repeat == "每隔N天" || weekMask != null
            val songLabel = homeRingtoneLabel(ringtoneDisplayName(a.ringUri, tracks))
            val cardInteraction = remember { MutableInteractionSource() }
            val timeColor by animateColorAsState(
                targetValue = if (a.enabled) foreground else Color(theme.muted),
                animationSpec = SmoothMotion.colorSpec(),
                label = "alarmTimeColor"
            )
            val dailyTint by animateColorAsState(
                targetValue = if (a.enabled) ProtoAccent else muted,
                animationSpec = SmoothMotion.colorSpec(),
                label = "alarmDailyTint"
            )
            val soundTint by animateColorAsState(
                targetValue = if (a.singing && a.enabled) ProtoAccent else muted,
                animationSpec = SmoothMotion.colorSpec(),
                label = "alarmSoundTint"
            )
            Box{
                Row(Modifier.fillMaxWidth().heightIn(min=83.dp)
                    .clip(shape)
                    .background(Brush.horizontalGradient(listOf(Color(theme.gradientStart),Color(theme.card))))
                    .border(1.dp,Color(theme.border),shape)
                    .combinedClickable(
                        interactionSource = cardInteraction,
                        indication = rememberSmoothIndication(accent = a.enabled),
                        onClick={if(deleting) deleting=false else edit(a)},
                        onLongClick={
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            deleting=true
                        }
                    )
                    .padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(
                            text = a.timeText(),
                            style = TextStyle(
                                fontSize = 37.sp,
                                lineHeight = 41.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = timeColor
                        )
                        Row(
                            Modifier.padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ){
                            if (a.pendingPermission) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = "待授权",
                                    modifier = Modifier.size(15.dp),
                                    tint = Color(theme.pending)
                                )
                            } else if (a.repeat == "每天") {
                                Icon(
                                    imageVector = Icons.Outlined.Repeat,
                                    contentDescription = "每天",
                                    modifier = Modifier.size(15.dp),
                                    tint = dailyTint
                                )
                            } else if (a.repeat == "每隔N天") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Repeat,
                                        contentDescription = "每隔 ${a.interval} 天",
                                        modifier = Modifier.size(14.dp),
                                        tint = muted
                                    )
                                    Text(
                                        text = "${a.interval}d",
                                        style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                        color = muted
                                    )
                                }
                            } else if (weekMask != null) {
                                WeekdayDots(mask = weekMask, enabled = a.enabled)
                            }

                            if (hasRuleBadge) {
                                Spacer(Modifier.size(3.dp).background(Color(theme.border), CircleShape))
                            }

                            if (a.soundType == AlarmSoundType.SILENT) {
                                Icon(
                                    imageVector = Icons.Outlined.VolumeOff,
                                    contentDescription = "静音",
                                    modifier = Modifier.size(15.dp),
                                    tint = muted
                                )
                            } else {
                                Icon(
                                    imageVector = if (a.singing) Icons.Outlined.Mic else Icons.Outlined.MusicNote,
                                    contentDescription = if (a.singing) "跟唱闹钟" else "普通闹钟",
                                    modifier = Modifier.size(15.dp),
                                    tint = soundTint
                                )
                                if (songLabel.isNotBlank()) {
                                    Text(
                                        text = songLabel,
                                        color = muted,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    SingSwitch(checked = a.enabled, onCheckedChange = { toggle(a) }, width = 48.dp, height = 28.dp)
                }
                if(deleting) {
                    val delInteraction = remember { MutableInteractionSource() }
                    Box(Modifier.align(Alignment.TopStart).offset((-6).dp,(-7).dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(theme.pending),CircleShape)
                        .clickable(
                            interactionSource = delInteraction,
                            indication = rememberSmoothIndication(accent = false)
                        ){delete(a);if(alarms.size==1)deleting=false},contentAlignment=Alignment.Center){
                        Icon(Icons.Outlined.Remove,"删除 ${a.timeText()} 闹钟",Modifier.size(17.dp),tint=Color(theme.background))
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
        }
    }
    if (alarms.isNotEmpty()) Spacer(Modifier.height(72.dp))
}

@Composable
internal fun RingtoneVibration(enabled:Boolean,change:(Boolean)->Unit){
    val theme = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).background(Color(theme.card),RoundedCornerShape(8.dp)).padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Icon(Icons.Outlined.Vibration,null,Modifier.size(22.dp),tint=muted)
        Text("此闹钟震动",Modifier.weight(1f),color=foreground)
        SingSwitch(checked = enabled, onCheckedChange = change, width = 44.dp, height = 26.dp)
    }
}

@Composable
internal fun RingtoneRow(track:Track,selected:Boolean,choose:()->Unit){
    val theme = LocalAppTheme.current
    val shape=RoundedCornerShape(14.dp)
    val rowInteraction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if(selected) Color(theme.gradientStart) else panel, SmoothMotion.colorSpec(), label = "ringRowBg")
    val borderColor by animateColorAsState(Color(if(selected) theme.accent else theme.border), SmoothMotion.colorSpec(), label = "ringRowBorder")
    val color by animateColorAsState(if(selected) ProtoAccent else foreground, SmoothMotion.colorSpec(), label = "ringRowText")
    val iconTint by animateColorAsState((if(selected) ProtoAccent else muted).copy(alpha=.56f), SmoothMotion.colorSpec(), label = "ringRowIcon")
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp)
        .clip(shape).background(bg)
        .border(1.dp,borderColor,shape)
        .clickable(
            interactionSource = rowInteraction,
            indication = rememberSmoothIndication(accent = selected),
            onClick = choose
        ).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Icon(Icons.Outlined.GraphicEq,null,Modifier.size(22.dp),tint=iconTint)
        Text(track.name,Modifier.weight(1f),color=color)
        Text(if(track.durationMs>0)"%02d:%02d".format(track.durationMs/60000,track.durationMs/1000%60) else "—:—",color=Color(theme.muted),fontSize=13.sp)
        Box(Modifier.size(20.dp)){if(selected)Icon(Icons.Outlined.Check,"已选",tint=ProtoAccent)}
    }
}

@Composable
internal fun PreviewCards(viewportHeight:Dp,track:String,uri:String,open:(Boolean)->Unit){
    val songLabel = remember(uri) { ringtoneDisplayName(uri, emptyList()) }
    val snoozeLabel = remember { com.singalarm.system.SnoozeNotification.buttonText(Alarm().snoozeSeconds) }
    val now by produceState(LocalDateTime.now()){while(true){value=LocalDateTime.now();delay(1000)}}
    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth().height(viewportHeight).background(Color(0xff0e1414)).padding(vertical=16.dp),contentAlignment=Alignment.Center){
        val cardWidth = maxWidth * 0.72f
        val side = ((maxWidth - cardWidth) / 2f).coerceAtLeast(16.dp)
        val h = minOf(cardWidth * (923f / 465f), (maxHeight - 36.dp).coerceAtLeast(360.dp))
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth(),
            pageSize = PageSize.Fixed(cardWidth),
            contentPadding = PaddingValues(horizontal = side),
            pageSpacing = 14.dp,
            beyondViewportPageCount = 1
        ) { index ->
            val singing = index == 1
            val active = pager.currentPage == index
            val playing = !pager.isScrollInProgress && pager.settledPage == index
            val shape = RoundedCornerShape(24.dp)
            val colors = com.singalarm.system.lockGradient(singing).map { Color(it) }
            val cardInteraction = remember { MutableInteractionSource() }
            val theme = LocalAppTheme.current
            Column(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        val pageOffset = ((pager.currentPage - index) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                        val s = 1f - 0.10f * pageOffset
                        scaleX = s
                        scaleY = s
                        alpha = 1f - 0.46f * pageOffset
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (singing) "跟唱闹钟" else "普通闹钟",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xffebf3f0),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier.fillMaxWidth().height(h)
                        .clip(shape).drawWithCache {
                            // CSS linear-gradient(165deg) from the reference cards.
                            val direction = Offset(.258819f, .965926f)
                            val extent = (size.width * direction.x + size.height * direction.y) / 2f
                            val gradient = Brush.linearGradient(
                                0f to colors[0], .45f to colors[1], 1f to colors[2],
                                start = size.center - direction * extent, end = size.center + direction * extent
                            )
                            onDrawBehind { drawRect(gradient) }
                        }.border(1.dp,Color(0xff46554f),shape)
                        .clickable(
                            interactionSource = cardInteraction,
                            indication = rememberSmoothIndication(accent = singing)
                        ) {
                            if (active) open(singing)
                            else scope.launch { pager.animateScrollToPage(index) }
                        }.padding(horizontal=16.dp,vertical=16.dp),
                    horizontalAlignment=Alignment.CenterHorizontally
                ){
                    Row(
                        Modifier.fillMaxWidth().height(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(R.drawable.brand_header_icon),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        if (singing) {
                            Box(
                                Modifier
                                    .background(Color(0x284B4F66), RoundedCornerShape(12.dp))
                                    .border(1.dp, Color(0x2E7B809C), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("强制关闭", color = Color(0x8AA6ABC2), fontSize = 9.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(now.format(DateTimeFormatter.ofPattern("M月d日 EEEE",Locale.CHINA)),color=Color(0xffabc0b9),fontSize=12.sp,textAlign=TextAlign.Center)
                    Text(now.format(DateTimeFormatter.ofPattern("HH:mm")),fontSize=58.sp,lineHeight=66.sp,fontWeight=FontWeight.Medium,color=Color(0xffebf3f0),textAlign=TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(songLabel,color=Color(0xffacb7b4),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .background(Color(theme.card), CircleShape)
                            .border(1.dp, Color(theme.border), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(snoozeLabel, color = Color(theme.foreground), fontSize = 11.sp)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AndroidView(
                            factory = { ctx ->
                                com.singalarm.system.RingWaveView(
                                    ctx,
                                    if (singing) com.singalarm.system.RingWaveView.Mode.SINGING
                                    else com.singalarm.system.RingWaveView.Mode.NORMAL
                                ).apply {
                                    engine.feedMusic(null, null, true)
                                    repeat(90) { engine.step(1f / 45f) }
                                }
                            },
                            update = { view ->
                                if (playing) view.start() else view.stop()
                            },
                            modifier = Modifier.fillMaxWidth().height(112.dp)
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().background(Color(theme.card), CircleShape)
                            .border(1.dp, Color(theme.border), CircleShape).padding(6.dp)
                    ) {
                        Box(
                            Modifier.align(Alignment.CenterStart).size(34.dp).background(Color(theme.gradientStart), CircleShape)
                                .border(1.5.dp, Color(theme.accent), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.ArrowForward, null, Modifier.size(15.dp), tint = Color(theme.accent))
                        }
                        Text(
                            if (singing) "滑动开始跟唱" else "滑动关闭闹钟",
                            color = Color(theme.muted),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 40.dp)
                        )
                        Icon(
                            Icons.Outlined.ChevronRight,
                            null,
                            Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(16.dp),
                            tint = Color(theme.muted)
                        )
                    }
                }
            }
        }
    }
}
