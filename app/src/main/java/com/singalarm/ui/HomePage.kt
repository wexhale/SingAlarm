package com.singalarm.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import android.content.SharedPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.system.DateFormatting
import com.singalarm.system.OccurrenceCalculator
import com.singalarm.ui.onboarding.LocalOnboardingRegistry
import com.singalarm.ui.onboarding.OnboardingCatalog
import com.singalarm.ui.onboarding.onboardingTarget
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
    page: AppPage,
    side: Dp,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean = true,
    action: @Composable () -> Unit = {}
) {
    val theme = LocalAppTheme.current
    val title = stringResource(page.titleRes)
    val backCd = stringResource(R.string.common_back)
    if (page == AppPage.PREVIEW) {
        Row(Modifier.fillMaxWidth().background(Color(0xff0e1414)).height(60.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SmoothIconButton(onClick = onBack) {
                Icon(SingAlarmIcons.ChevronLeft, backCd, Modifier.size(SingAlarmIconSize.TopBarBack), tint = Color.White)
            }
            Text(title, color = Color(0xffedf4f1), fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Color(0xff34403d))
        return
    }
    if (page == AppPage.PERMISSIONS) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SmoothIconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(SingAlarmIcons.ChevronLeft, backCd, Modifier.size(SingAlarmIconSize.TopBarBack), tint = NormalIconTint)
            }
            Text(title, color = foreground, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        HorizontalDivider(color = Color(theme.border).copy(alpha = 0.6f))
        return
    }
    val root = page == AppPage.ALARMS || page == AppPage.SETTINGS
    if (root) {
        Row(
            Modifier.fillMaxWidth().padding(start = side, end = side, top = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = foreground, fontSize = 28.sp, lineHeight = 35.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Image(
                    painter = painterResource(R.drawable.brand_header_icon),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Text("SingAlarm", fontSize = 14.sp, lineHeight = 21.sp, color = ProtoAccent, fontWeight = FontWeight.Bold)
            }
        }
    } else {
        Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp)) {
            SmoothIconButton(onClick = onBack, Modifier.align(Alignment.CenterStart).size(44.dp)) {
                Icon(SingAlarmIcons.ChevronLeft, backCd, Modifier.size(SingAlarmIconSize.TopBarBack), tint = NormalIconTint)
            }
            Text(title, Modifier.align(Alignment.CenterStart).padding(start = 58.dp),
                color = foreground, fontWeight = FontWeight.Bold, fontSize = 23.sp)
            Box(Modifier.align(Alignment.CenterEnd)) { action() }
            if (page == AppPage.REPEAT) {
                val (spinTrigger, triggerSave) = rememberWindUpConfirm(onConfirm = onSave)
                SmoothIconButton(onClick = triggerSave, Modifier.align(Alignment.CenterEnd).size(44.dp), enabled = saveEnabled, accent = true) {
                    WindUpCheckIcon(stringResource(R.string.repeat_save_cd), size = 30.dp, spinTrigger = spinTrigger, alpha = if (saveEnabled) 1f else .38f)
                }
            }
        }
        HorizontalDivider(color = line)
    }
}

@Composable
internal fun AppNav(page: AppPage, select: (AppPage) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(ProtoBackground)
            .padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(AppPage.ALARMS to SingAlarmIcons.Alarm, AppPage.SETTINGS to SingAlarmIcons.Settings).forEach { (tab, icon) ->
            val selected = page == tab
            val label = stringResource(tab.titleRes)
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
                        onClick = { select(tab) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, label, Modifier.size(SingAlarmIconSize.Large), tint = iconTint)
            }
        }
    }
}

internal fun Alarm.nextOccurrence(after: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
    OccurrenceCalculator(hour, minute, repeat, weekdays, interval, anchorDay, zone, skipAt).next(after)

private val CLIP_RANGE_SUFFIX = Regex("""[•·]\s*\d{2}:\d{2}\s*-\s*\d{2}:\d{2}$""")
private const val HOME_FAB_DOCK_LEFT_KEY = "home_add_fab_dock_left"
private const val HOME_FAB_Y_FRACTION_KEY = "home_add_fab_y_fraction"

internal fun formatCountdownHms(remainingMs: Long): String {
    val totalSeconds = ceil(remainingMs.coerceAtLeast(0L) / 1000.0).toLong().coerceAtLeast(1L)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}

internal fun homeRingtoneLabel(rawName: String): String =
    rawName.replace(CLIP_RANGE_SUFFIX, "").trim()

internal fun alarmWeekdayMask(alarm: Alarm): Int? = when (AlarmRepeat.normalize(alarm.repeat)) {
    AlarmRepeat.WEEKDAYS -> 0b0011111
    AlarmRepeat.CUSTOM -> alarm.weekdays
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
    val onboardingRegistry = LocalOnboardingRegistry.current
    val ballSize = 64.dp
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
    val pressed by fabInteraction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            dragging -> 1.08f
            pressed -> 0.90f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "fabScale"
    )

    val addAlarmCd = stringResource(R.string.home_add_alarm_cd)
    Box(
        modifier = Modifier
            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
            .size(ballSize)
            .onboardingTarget(OnboardingCatalog.TARGET_ALARMS_FAB)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics {
                contentDescription = addAlarmCd
                role = Role.Button
            }
            .clickable(
                interactionSource = fabInteraction,
                indication = null,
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
                        onboardingRegistry?.notifyAction(OnboardingCatalog.STEP_ALARMS_FAB_DRAG)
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
        FilledDialAlarmIcon(
            imageVector = SingAlarmIcons.FloatingAdd,
            contentDescription = null,
            size = 54.dp,
            tint = ProtoAccent,
            faceFill = Color(theme.background)
        )
    }
}

@Composable
private fun FilledDialAlarmIcon(
    imageVector: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    size: Dp,
    tint: Color,
    faceFill: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                drawCircle(
                    color = faceFill,
                    radius = this.size.minDimension * (6.4f / 24f),
                    center = Offset(this.size.width * 0.5f, this.size.height * (14f / 24f))
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            tint = tint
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
    val ctx = LocalContext.current
    val haptic=LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val now by produceState(System.currentTimeMillis(), lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val current = System.currentTimeMillis()
                value = current
                val nextTickDelay = (1000L - (current % 1000L)).coerceAtLeast(16L)
                delay(nextTickDelay)
            }
        }
    }
    val next = alarms.filter { it.enabled }.mapNotNull { it.nextOccurrence(now) }.minOrNull()
    val date = next?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    val remainingMs = next?.let { (it - now).coerceAtLeast(0L) } ?: 0L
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
                    stringResource(R.string.home_next_ring),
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
            val countdownTarget = if (next != null) Modifier.onboardingTarget(OnboardingCatalog.TARGET_ALARMS_COUNTDOWN) else Modifier
            Row(
                Modifier.padding(top = 8.dp)
                    .then(countdownTarget),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (next != null) {
                    Icon(
                        imageVector = SingAlarmIcons.HourglassEmpty,
                        contentDescription = null,
                        modifier = Modifier
                            .size(SingAlarmIconSize.Medium)
                            .alignBy { (it.measuredHeight * (20.675f / 24f)).roundToInt() },
                        tint = ProtoAccent
                    )
                    Text(
                        text = formatCountdownHms(remainingMs),
                        modifier = Modifier.alignByBaseline(),
                        style = TextStyle(
                            fontSize = 18.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        color = ProtoAccent
                    )
                } else {
                    Icon(
                        imageVector = SingAlarmIcons.AlarmOff,
                        contentDescription = stringResource(R.string.home_no_enabled_alarms_cd),
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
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
    var taggedFirstAlarmCard = false
    (named+"").forEach{label->
        val items=groups[label].orEmpty()
        if(named.isNotEmpty() && items.isNotEmpty())Text(label.ifEmpty{ stringResource(R.string.common_other) },Modifier.padding(bottom=8.dp),color=muted,fontSize=14.sp)
        items.forEach{a->
            val firstCardTarget = if (!taggedFirstAlarmCard) {
                taggedFirstAlarmCard = true
                Modifier.onboardingTarget(OnboardingCatalog.TARGET_ALARMS_FIRST_CARD)
            } else Modifier
            val shape=RoundedCornerShape(16.dp)
            val normalizedRepeat = AlarmRepeat.normalize(a.repeat)
            val weekMask = alarmWeekdayMask(a)
            val hasRuleBadge = a.pendingPermission || normalizedRepeat == AlarmRepeat.DAILY || normalizedRepeat == AlarmRepeat.INTERVAL_DAYS || weekMask != null
            val songLabel = homeRingtoneLabel(ringtoneDisplayName(ctx, a.ringUri, tracks))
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
                targetValue = when {
                    a.singing && a.enabled -> ProtoAccent
                    a.enabled -> NormalIconTint
                    else -> muted
                },
                animationSpec = SmoothMotion.colorSpec(),
                label = "alarmSoundTint"
            )
            Box{
                Row(Modifier.fillMaxWidth().heightIn(min=83.dp)
                    .then(firstCardTarget)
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
                                    imageVector = SingAlarmIcons.WarningAmber,
                                    contentDescription = stringResource(R.string.home_pending_permission),
                                    modifier = Modifier.size(SingAlarmIconSize.Small),
                                    tint = Color(theme.pending)
                                )
                            } else if (normalizedRepeat == AlarmRepeat.DAILY) {
                                Icon(
                                    imageVector = SingAlarmIcons.Repeat,
                                    contentDescription = stringResource(R.string.repeat_daily),
                                    modifier = Modifier.size(SingAlarmIconSize.Small),
                                    tint = dailyTint
                                )
                            } else if (normalizedRepeat == AlarmRepeat.INTERVAL_DAYS) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = SingAlarmIcons.Repeat,
                                        contentDescription = stringResource(R.string.repeat_every_n_days_value, a.interval),
                                        modifier = Modifier.size(SingAlarmIconSize.Small),
                                        tint = if (a.enabled) NormalIconTint else muted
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
                                    imageVector = SingAlarmIcons.VolumeOff,
                                    contentDescription = stringResource(R.string.home_silent),
                                    modifier = Modifier.size(SingAlarmIconSize.Small),
                                    tint = muted
                                )
                            } else {
                                Icon(
                                    imageVector = if (a.singing) SingAlarmIcons.Mic else SingAlarmIcons.MusicNote,
                                    contentDescription = stringResource(if (a.singing) R.string.home_singing_alarm else R.string.home_normal_alarm),
                                    modifier = Modifier.size(SingAlarmIconSize.Small),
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
                    val delPressed by delInteraction.collectIsPressedAsState()
                    val delScale by animateFloatAsState(
                        targetValue = if (delPressed) 0.88f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "delScale"
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .offset((-11).dp, (-12).dp)
                            .size(36.dp)
                            .clickable(
                                interactionSource = delInteraction,
                                indication = null,
                                role = Role.Button
                            ) { delete(a); if (alarms.size == 1) deleting = false },
                        contentAlignment = Alignment.Center
                    ) {
                        FilledDialAlarmIcon(
                            imageVector = SingAlarmIcons.Remove,
                            contentDescription = stringResource(R.string.home_delete_alarm_cd, a.timeText()),
                            size = 26.dp,
                            tint = Color(theme.pending),
                            faceFill = Color(theme.background),
                            modifier = Modifier.graphicsLayer {
                                scaleX = delScale
                                scaleY = delScale
                            }
                        )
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
        Icon(SingAlarmIcons.Vibration,null,Modifier.size(SingAlarmIconSize.Medium),tint=if(enabled) NormalIconTint else muted)
        Text(stringResource(R.string.editor_vibrate_alarm),Modifier.weight(1f),color=foreground)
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
        val ctx = LocalContext.current
        Icon(SingAlarmIcons.GraphicEq,null,Modifier.size(SingAlarmIconSize.Medium),tint=iconTint)
        Text(track.localizedName(ctx),Modifier.weight(1f),color=color)
        Text(if(track.durationMs>0)"%02d:%02d".format(track.durationMs/60000,track.durationMs/1000%60) else "—:—",color=Color(theme.muted),fontSize=13.sp)
        Box(Modifier.size(SingAlarmIconSize.Medium)){if(selected)Icon(SingAlarmIcons.Check,stringResource(R.string.common_selected),tint=ProtoAccent)}
    }
}

@Composable
internal fun PreviewCards(viewportHeight:Dp,track:String,uri:String,open:(Boolean)->Unit){
    val ctx = LocalContext.current
    val songLabel = remember(ctx, track, uri) { track.ifBlank { ringtoneDisplayName(ctx, uri, emptyList()) } }
    val snoozeLabel = remember(ctx) { com.singalarm.system.SnoozeNotification.buttonText(ctx, Alarm().snoozeSeconds) }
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
                    stringResource(if (singing) R.string.home_singing_alarm else R.string.home_normal_alarm),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xffebf3f0),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                val previewTarget = if (active) Modifier.onboardingTarget(OnboardingCatalog.TARGET_PREVIEW_CARD) else Modifier
                Column(
                    Modifier.fillMaxWidth().height(h)
                        .then(previewTarget)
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
                                Text(
                                    stringResource(R.string.ring_force_close),
                                    color = Color(0x8AA6ABC2),
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.Both
                                        )
                                    )
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(DateFormatting.formatMonthDayWeekday(ctx, now),color=Color(0xffabc0b9),fontSize=12.sp,textAlign=TextAlign.Center)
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
                            Icon(SingAlarmIcons.ArrowForward, null, Modifier.size(SingAlarmIconSize.Small), tint = Color(theme.accent))
                        }
                        Text(
                            stringResource(if (singing) R.string.notif_ring_slide_sing else R.string.notif_ring_slide_dismiss),
                            color = Color(theme.muted),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 40.dp)
                        )
                        Icon(
                            SingAlarmIcons.ChevronRight,
                            null,
                            Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(SingAlarmIconSize.Small),
                            tint = Color(theme.muted)
                        )
                    }
                }
            }
        }
    }
}
