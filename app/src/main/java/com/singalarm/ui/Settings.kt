package com.singalarm.ui

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.*
import androidx.lifecycle.*
import com.singalarm.data.*
import com.singalarm.system.OemCompatibility
import com.singalarm.system.OemSettingAction
import com.singalarm.system.OemSettingStep
import com.singalarm.system.OemSettingsNavigator
import com.singalarm.system.SingingSettings
import com.singalarm.system.RING_CHANNEL_ID
import com.singalarm.system.ensureRingChannel
import com.singalarm.ui.brand.BrandLaunch
import com.singalarm.ui.brand.BrandLaunchPreviewStage
import com.singalarm.ui.brand.brandAnimationEnabled
import com.singalarm.ui.brand.LaunchStyle
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal const val BRAND_LAUNCH_ANIMATION_KEY = "brandLaunchAnimation"

internal object SettingsRanges {
    val durationSeconds = 5..60
    val percent = 0..100
}

@Composable
internal fun Settings(recognition:Boolean,alarms:List<Alarm>, tracks:List<Track>,defaultUri:String,open:(String)->Unit,vibrate:(Boolean)->Unit){
    val ctx=LocalContext.current
    val prefs=Prefs.shared(ctx)
    val snapshot = SingingSettings.read(prefs::getInt)
    val theme = LocalAppTheme.current
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    @Composable fun divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    if (recognition) {
        RecognitionParamsSection(prefs = prefs, snapshot = snapshot)
        return
    }
    val compact = LocalConfiguration.current.screenWidthDp <= 375
    val sectionGap = if (compact) 18.dp else 20.dp
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    @Composable fun heading(title: String) {
        Text(
            title,
            Modifier.padding(start = 2.dp),
            color = muted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
    }
    @Composable fun card(content: @Composable ColumnScope.() -> Unit) {
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape), content = content)
    }
    val rowPadding = if (compact) 14.dp else 16.dp
    @Composable fun item(
        label: String,
        icon: ImageVector,
        interaction: Modifier,
        labelContentDescription: String? = null,
        trailing: @Composable () -> Unit
    ) {
        Row(
            Modifier.fillMaxWidth().then(interaction).heightIn(min = 52.dp)
                .padding(horizontal = rowPadding, vertical = 10.dp)
                .then(
                    if (labelContentDescription != null) Modifier.semantics { contentDescription = labelContentDescription }
                    else Modifier
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(18.dp), tint = muted)
            }
            Text(
                label,
                Modifier.weight(1f),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            trailing()
        }
    }
    @Composable fun link(
        label: String,
        icon: ImageVector,
        labelContentDescription: String? = null,
        trailingExtra: (@Composable () -> Unit)? = null,
        click: () -> Unit
    ) {
        item(label, icon, Modifier.clickable(onClick = click), labelContentDescription) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                trailingExtra?.invoke()
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = muted)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
    heading("跟唱识别")
    Spacer(Modifier.height(8.dp))
    RecognitionCard(prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds), snapshot) {
        open("识别参数")
    }
    Spacer(Modifier.height(sectionGap))
    heading("声音")
    Spacer(Modifier.height(8.dp))
    card {
        val ringtoneName = ringtoneDisplayName(defaultUri, tracks)
        link(
            label = ringtoneName,
            icon = Icons.Outlined.MusicNote,
            labelContentDescription = "默认铃声，$ringtoneName"
        ) { open("默认铃声") }
        divider()
        SystemAlarmVolume(rowPadding)
        divider()
        val allOn = alarms.isNotEmpty() && alarms.all { it.vibration }
        val vibration = if (alarms.isEmpty()) prefs.getBoolean("vibration", true) else allOn
        item(
            label = "振动",
            icon = Icons.Outlined.Vibration,
            interaction = Modifier
                .alpha(if (alarms.isNotEmpty()) 1f else 0.42f)
                .toggleable(
                    value = vibration,
                    enabled = alarms.isNotEmpty(),
                    role = Role.Switch,
                    onValueChange = { confirm = it }
                ),
            labelContentDescription = "所有闹钟振动"
        ) {
            SingSwitch(checked = vibration, onCheckedChange = null)
        }
        divider()
        link("铃声库", Icons.Outlined.LibraryMusic) { open("铃声库") }
    }
    Spacer(Modifier.height(sectionGap))
    heading("体验与系统")
    Spacer(Modifier.height(8.dp))
    card {
        item("主题", Icons.Outlined.Palette, Modifier, labelContentDescription = "主题配色") {
            Row(
                Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(AppTheme.Midnight, AppTheme.Graphite).forEach { option ->
                    ThemeSwatchDot(
                        option = option,
                        selected = option == theme,
                        ringColor = accent
                    ) {
                        Prefs.dpSettings(ctx).edit().putString(AppTheme.KEY, option.id).apply()
                    }
                }
            }
        }
        divider()
        var animationEnabled by remember(prefs) { mutableStateOf(brandAnimationEnabled(prefs)) }
        var selectedStyle by remember(prefs) { mutableStateOf(LaunchStyle.saved(prefs)) }
        var draftStyle by rememberSaveable { mutableStateOf(selectedStyle) }
        var pickingStyle by rememberSaveable { mutableStateOf(false) }
        var previewStyle by remember { mutableStateOf<LaunchStyle?>(null) }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = rowPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 52.dp)
                    .clickable {
                        if (!animationEnabled) {
                            prefs.edit().putBoolean(BRAND_LAUNCH_ANIMATION_KEY, true).apply()
                            animationEnabled = true
                        }
                        draftStyle = selectedStyle
                        pickingStyle = true
                    }
                    .semantics {
                        contentDescription = if (animationEnabled) "开屏动画样式，${selectedStyle.label}" else "开启开屏动画并选择样式"
                    },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Animation, null, Modifier.size(18.dp), tint = muted)
                }
                Text(
                    "开屏",
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (animationEnabled) {
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = accent)
                }
            }
            SingSwitch(
                checked = animationEnabled,
                onCheckedChange = { enabled ->
                    prefs.edit().putBoolean(BRAND_LAUNCH_ANIMATION_KEY, enabled).apply()
                    animationEnabled = enabled
                },
                modifier = Modifier.semantics { contentDescription = "开屏动画开关" }
            )
        }
        if (pickingStyle && previewStyle == null) {
            LaunchStylePickerDialog(
                initialStyle = draftStyle,
                onDismiss = { pickingStyle = false },
                onPreviewFullscreen = { style ->
                    draftStyle = style
                    previewStyle = style
                },
                onConfirm = { style ->
                    selectedStyle = style
                    draftStyle = style
                    prefs.edit().putString(LaunchStyle.preference, style.name).apply()
                    pickingStyle = false
                }
            )
        }
        previewStyle?.let { style ->
            Dialog(
                onDismissRequest = { previewStyle = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { previewStyle = null }
                ) {
                    BrandLaunch(true, true, style, { previewStyle = null }) {}
                }
            }
        }
        divider()
        link("预览", Icons.Outlined.GpsFixed, labelContentDescription = "设置预览") { open("预览") }
        divider()
        val pending = pendingPermissionCount(permissionStatuses().values)
        link(
            label = "权限",
            icon = Icons.Outlined.Shield,
            labelContentDescription = if (pending == 0) "权限管理，全部正常" else "权限管理，${pending} 项待处理",
            trailingExtra = {
                if (pending == 0) {
                    Spacer(Modifier.size(8.dp).background(accent, CircleShape))
                } else {
                    val pendingColor = Color(theme.pending)
                    Box(
                        Modifier.defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                            .background(pendingColor.copy(alpha = .16f), CircleShape)
                            .border(1.dp, pendingColor, CircleShape)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            pending.toString(),
                            color = pendingColor,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        ) { open("权限管理") }
        divider()
        link("关于", Icons.Outlined.Info, labelContentDescription = "关于 SingAlarm") { open("关于") }
    }
    Spacer(Modifier.height(20.dp))
    confirm?.let { enabling ->
        SingAlarmDialog(
            if(enabling) "开启所有闹钟铃声震动？" else "关闭所有闹钟铃声震动？",
            listOf(
                DialogAction(if(enabling) "确认开启" else "确认关闭") { confirm=null; vibrate(enabling) },
                DialogAction("取消") { confirm=null }
            )
        ) { confirm=null }
    }
}

@Composable
private fun ThemeSwatchDot(option: AppTheme, selected: Boolean, ringColor: Color, onClick: () -> Unit) {
    val bgColor = Color(option.background)
    val accentColor = Color(option.accent)
    val interactionSource = remember { MutableInteractionSource() }
    val animatedRing by animateColorAsState(
        targetValue = if (selected) ringColor else Color.Transparent,
        animationSpec = SmoothMotion.colorSpec(),
        label = "swatchRing"
    )
    Box(
        Modifier.size(44.dp)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = rememberSmoothIndication(accent = selected),
                role = Role.RadioButton,
                onClick = onClick
            )
            .semantics { contentDescription = option.label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(28.dp)
                .border(2.dp, animatedRing, CircleShape)
                .padding(3.dp)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(bgColor)
                val triangle = Path().apply {
                    moveTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(triangle, accentColor)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LaunchStylePickerDialog(
    initialStyle: LaunchStyle,
    onDismiss: () -> Unit,
    onPreviewFullscreen: (LaunchStyle) -> Unit,
    onConfirm: (LaunchStyle) -> Unit
) {
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val border = Color(theme.border)
    val styles = LaunchStyle.entries
    val initialPage = styles.indexOf(initialStyle).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { styles.size })
    val scope = rememberCoroutineScope()
    val config = LocalConfiguration.current
    val screenRatio = (config.screenWidthDp.toFloat() / config.screenHeightDp.coerceAtLeast(1).toFloat())
        .coerceIn(0.42f, 0.58f)
    val cardHeight = minOf(368.dp, (config.screenHeightDp * 0.44f).dp)
    val cardWidth = cardHeight * screenRatio

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogShape = RoundedCornerShape(26.dp)
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(dialogShape)
                .background(Color(theme.card))
                .border(1.dp, border, dialogShape)
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top: 3 pure-icon style indicators
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                styles.forEachIndexed { index, style ->
                    val active = pagerState.currentPage == index
                    val pillShape = RoundedCornerShape(15.dp)
                    val pillInteraction = remember { MutableInteractionSource() }
                    val pillBg by animateColorAsState(
                        if (active) accent.copy(alpha = 0.14f) else Color(theme.background),
                        SmoothMotion.colorSpec(),
                        label = "stylePillBg"
                    )
                    val pillBorder by animateColorAsState(
                        if (active) accent.copy(alpha = 0.52f) else border,
                        SmoothMotion.colorSpec(),
                        label = "stylePillBorder"
                    )
                    val glyphTint by animateColorAsState(
                        if (active) accent else muted,
                        SmoothMotion.colorSpec(),
                        label = "styleGlyphTint"
                    )
                    Box(
                        Modifier.weight(1f).height(48.dp)
                            .clip(pillShape)
                            .background(pillBg)
                            .border(
                                width = if (active) 1.5.dp else 1.dp,
                                color = pillBorder,
                                shape = pillShape
                            )
                            .selectable(
                                selected = active,
                                interactionSource = pillInteraction,
                                indication = rememberSmoothIndication(accent = active),
                                role = Role.Tab
                            ) {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }
                            .semantics { contentDescription = style.label },
                        contentAlignment = Alignment.Center
                    ) {
                        LaunchStyleGlyph(style = style, tint = glyphTint)
                    }
                }
            }

            // Middle: swipeable portrait phone-ratio carousel (continuous scroll-linked scale/alpha)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val sidePadding = ((maxWidth - cardWidth) / 2).coerceAtLeast(16.dp)
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                    pageSize = PageSize.Fixed(cardWidth),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                    pageSpacing = 14.dp,
                    beyondViewportPageCount = 1
                ) { index ->
                    val style = styles[index]
                    val active = pagerState.currentPage == index
                    val playing = !pagerState.isScrollInProgress && pagerState.settledPage == index
                    val cardShape = RoundedCornerShape(22.dp)
                    val cardBorder by animateColorAsState(
                        if (active) accent.copy(alpha = 0.52f) else border,
                        SmoothMotion.colorSpec(),
                        label = "styleCardBorder"
                    )
                    Box(
                        Modifier.width(cardWidth).height(cardHeight)
                            .graphicsLayer {
                                val pageOffset = kotlin.math.abs(
                                    (pagerState.currentPage - index) + pagerState.currentPageOffsetFraction
                                ).coerceIn(0f, 1f)
                                val s = 1f - 0.12f * pageOffset
                                scaleX = s
                                scaleY = s
                                alpha = 1f - 0.54f * pageOffset
                            }
                            .clip(cardShape)
                            .background(Color(theme.background))
                            .border(
                                width = 1.5.dp,
                                color = cardBorder,
                                shape = cardShape
                            )
                            .clickable {
                                if (active) onPreviewFullscreen(style)
                                else scope.launch { pagerState.animateScrollToPage(index) }
                            }
                            .semantics {
                                contentDescription = if (active) "全屏预览${style.label}" else "切换到${style.label}"
                            }
                    ) {
                        BrandLaunchPreviewStage(
                            style = style,
                            playing = playing,
                            modifier = Modifier.fillMaxSize()
                        )
                        val fsShape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier.align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(32.dp)
                                .graphicsLayer {
                                    val pageOffset = kotlin.math.abs(
                                        (pagerState.currentPage - index) + pagerState.currentPageOffsetFraction
                                    ).coerceIn(0f, 1f)
                                    alpha = (1f - pageOffset * 2f).coerceIn(0f, 1f)
                                }
                                .clip(fsShape)
                                .background(Color(theme.card).copy(alpha = 0.84f))
                                .border(1.dp, border, fsShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Fullscreen, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            // Bottom: equal-width [✕] cancel and [✓] confirm icon buttons
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val btnShape = RoundedCornerShape(16.dp)
                val cancelInteraction = remember { MutableInteractionSource() }
                val confirmInteraction = remember { MutableInteractionSource() }
                Box(
                    Modifier.weight(1f).height(48.dp)
                        .clip(btnShape)
                        .background(Color(theme.background))
                        .border(1.dp, border, btnShape)
                        .clickable(
                            interactionSource = cancelInteraction,
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button,
                            onClick = onDismiss
                        )
                        .semantics { contentDescription = "取消" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Close, null, Modifier.size(20.dp), tint = muted)
                }
                Box(
                    Modifier.weight(1f).height(48.dp)
                        .clip(btnShape)
                        .background(accent)
                        .clickable(
                            interactionSource = confirmInteraction,
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button
                        ) { onConfirm(styles[pagerState.currentPage]) }
                        .semantics { contentDescription = "完成" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(22.dp), tint = Color(theme.background))
                }
            }
        }
    }
}

@Composable
private fun LaunchStyleGlyph(style: LaunchStyle, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (style) {
            LaunchStyle.Ring -> {
                drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                val hands = Path().apply {
                    moveTo(w * 0.5f, h * 0.31f)
                    lineTo(w * 0.5f, h * 0.5f)
                    lineTo(w * 0.63f, h * 0.58f)
                }
                drawPath(hands, tint, style = stroke)
            }
            LaunchStyle.Together -> {
                drawCircle(tint, radius = w * 0.18f, center = Offset(w * 0.5f, h * 0.29f), style = stroke)
                val hands = Path().apply {
                    moveTo(w * 0.5f, h * 0.21f)
                    lineTo(w * 0.5f, h * 0.29f)
                    lineTo(w * 0.56f, h * 0.33f)
                }
                drawPath(hands, tint, style = stroke)
                val wave = Path().apply {
                    moveTo(w * 0.12f, h * 0.73f)
                    lineTo(w * 0.29f, h * 0.73f)
                    lineTo(w * 0.38f, h * 0.58f)
                    lineTo(w * 0.48f, h * 0.86f)
                    lineTo(w * 0.59f, h * 0.60f)
                    lineTo(w * 0.68f, h * 0.73f)
                    lineTo(w * 0.88f, h * 0.73f)
                }
                drawPath(wave, tint, style = stroke)
            }
            LaunchStyle.Sequential -> {
                drawCircle(tint, radius = w * 0.17f, center = Offset(w * 0.27f, h * 0.5f), style = stroke)
                val hands = Path().apply {
                    moveTo(w * 0.27f, h * 0.42f)
                    lineTo(w * 0.27f, h * 0.5f)
                    lineTo(w * 0.33f, h * 0.54f)
                }
                drawPath(hands, tint, style = stroke)
                val wave = Path().apply {
                    moveTo(w * 0.52f, h * 0.5f)
                    lineTo(w * 0.60f, h * 0.5f)
                    lineTo(w * 0.66f, h * 0.32f)
                    lineTo(w * 0.75f, h * 0.68f)
                    lineTo(w * 0.82f, h * 0.5f)
                    lineTo(w * 0.89f, h * 0.5f)
                }
                drawPath(wave, tint, style = stroke)
            }
        }
    }
}

@Composable
private fun RecognitionCard(duration: Int, settings: SingingSettings, open: () -> Unit) {
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val foreground = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(22.dp)
    val volumeText = if (settings.volume == 0) "最低" else "${settings.volume}%"
    val cardInteraction = remember { MutableInteractionSource() }
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(theme.gradientStart), Color(theme.gradientMiddle), Color(theme.gradientEnd))))
            .drawBehind {
                val center = Offset(size.width * .86f, size.height * .83f)
                drawCircle(Color(theme.gradientStart).copy(alpha = 22 / 255f), 147.dp.toPx(), center, style = Stroke(29.dp.toPx()))
                drawCircle(Color(theme.gradientStart).copy(alpha = 66 / 255f), 118.dp.toPx(), center, style = Stroke(28.dp.toPx()))
                drawCircle(Color(theme.accent).copy(alpha = 117 / 255f), 104.dp.toPx(), center, style = Stroke(1.dp.toPx()))
            }
            .border(1.dp, Color(theme.border), shape)
            .clickable(
                interactionSource = cardInteraction,
                indication = rememberSmoothIndication(accent = true),
                role = Role.Button,
                onClick = open
            )
            .semantics {
                contentDescription = "跟唱识别，时长 ${duration} 秒，音量 ${volumeText}，音调 ${settings.pitch}%"
            }
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val iconShape = RoundedCornerShape(13.dp)
            Box(Modifier.size(40.dp).background(Color(theme.gradientStart), iconShape)
                .border(1.dp, Color(theme.border), iconShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Mic, null, Modifier.size(20.dp), tint = muted)
            }
            Text("跟唱识别", Modifier.weight(1f), color = foreground, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = muted)
        }
        val statsShape = RoundedCornerShape(14.dp)
        Row(
            Modifier.fillMaxWidth()
                .background(Color(theme.background).copy(alpha = 220 / 255f), statsShape)
                .border(1.dp, Color(theme.border), statsShape)
                .padding(vertical = 10.dp, horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            @Composable fun metric(
                icon: ImageVector,
                value: String,
                unit: String,
                progress: Float,
                smallValue: Boolean = false
            ) {
                Column(
                    Modifier.weight(1f).padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, null, Modifier.size(15.dp), tint = muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                value,
                                Modifier.alignByBaseline(),
                                color = accent,
                                fontSize = if (smallValue) 15.sp else 17.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            if (unit.isNotEmpty()) {
                                Text(
                                    unit,
                                    Modifier.alignByBaseline(),
                                    color = foreground,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(3.dp).background(Color(theme.border), CircleShape)) {
                        Spacer(
                            Modifier.fillMaxWidth(progress.coerceIn(0.06f, 1f))
                                .fillMaxHeight()
                                .background(accent, CircleShape)
                        )
                    }
                }
            }
            val durationProgress = (duration - SettingsRanges.durationSeconds.first).toFloat() /
                (SettingsRanges.durationSeconds.last - SettingsRanges.durationSeconds.first).toFloat()
            metric(Icons.Outlined.Timer, duration.toString(), "s", durationProgress)
            Spacer(Modifier.width(1.dp).height(28.dp).background(Color(theme.border)))
            metric(
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                value = if (settings.volume == 0) "最低" else settings.volume.toString(),
                unit = if (settings.volume == 0) "" else "%",
                progress = settings.volume / 100f,
                smallValue = settings.volume == 0
            )
            Spacer(Modifier.width(1.dp).height(28.dp).background(Color(theme.border)))
            metric(Icons.Outlined.MusicNote, settings.pitch.toString(), "%", settings.pitch / 100f)
        }
    }
}

internal data class PermissionStatus(
    val ready: Boolean,
    val optional: Boolean = false,
    val label: String = when {
        ready -> "已允许"
        optional -> "可选"
        else -> "未允许"
    }
)

internal fun pendingPermissionCount(statuses: Collection<PermissionStatus>): Int =
    statuses.count { !it.optional && !it.ready }

internal fun permissionSummaryCounts(statuses: Collection<PermissionStatus>): Pair<Int, Int> {
    val required = statuses.filter { !it.optional }
    return required.count { it.ready } to required.size
}

private enum class PermissionVisualState { READY, PENDING, OPTIONAL, MANUAL }

private enum class PermissionGuideDialog { RING_CHANNEL, BACKGROUND }

private val audioPermissionName get() = if (Build.VERSION.SDK_INT >= 33) "音乐和音频" else "存储"

private val audioReadPermission get() =
    if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
private fun permissionStatuses(refresh: Int = 0): Map<String,PermissionStatus> {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return remember(ctx,resumed,refresh) {
        val access = com.singalarm.system.AlarmAccess.states(ctx)
        val granted = com.singalarm.system.PermissionGrantState.GRANTED
        val notifications = ctx.getSystemService(NotificationManager::class.java)
        val importance = notifications.ensureRingChannel().importance
        buildMap {
            put("通知", PermissionStatus(access.notifications == granted))
            if(Build.VERSION.SDK_INT>=34) put("全屏通知", PermissionStatus(access.fullScreen == granted))
            put("闹钟和提醒", PermissionStatus(access.exact == granted))
            put("麦克风", PermissionStatus(access.microphone == granted))
            put("忽略电池优化", PermissionStatus(access.battery == granted))
            put("闹钟响铃", PermissionStatus(importance != NotificationManager.IMPORTANCE_NONE, label = when (importance) {
                NotificationManager.IMPORTANCE_NONE -> "已关闭"
                NotificationManager.IMPORTANCE_MIN -> "最低"
                NotificationManager.IMPORTANCE_LOW -> "低"
                NotificationManager.IMPORTANCE_DEFAULT -> "默认"
                NotificationManager.IMPORTANCE_HIGH -> "高"
                NotificationManager.IMPORTANCE_MAX -> "最高"
                else -> "查看设置"
            }))
            put(audioPermissionName, PermissionStatus(
                ready = ctx.checkSelfPermission(audioReadPermission) == PackageManager.PERMISSION_GRANTED,
                optional = true
            ))
        }
    }
}

@Composable
internal fun Permissions(firstLaunch: Boolean){
    val ctx=LocalContext.current
    var revision by remember {mutableIntStateOf(0)}
    val activity = ctx as com.singalarm.MainActivity
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){revision++}
    val statuses = permissionStatuses(revision)
    val uri=Uri.parse("package:${ctx.packageName}")
    val family = OemCompatibility.detectFamily(Build.MANUFACTURER, Build.BRAND)
    val ringGuide = remember(family) { OemCompatibility.ringChannelGuide(family) }
    val backgroundGuide = remember(family, ctx) { OemCompatibility.backgroundGuide(family, ctx.packageName) }
    var activeDialog by rememberSaveable { mutableStateOf<PermissionGuideDialog?>(null) }
    var backgroundFallback by rememberSaveable { mutableStateOf(false) }

    fun details() {
        runCatching { activity.openPermissionSettings(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
            .onFailure { android.widget.Toast.makeText(ctx, "无法打开系统设置，请手动前往系统设置", android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun request(permission: String) {
        val prefs = Prefs.shared(ctx)
        val asked = "requested:$permission"
        if (prefs.getBoolean(asked,false) && !activity.shouldShowRequestPermissionRationale(permission)) {
            details()
        } else {
            prefs.edit().putBoolean(asked,true).apply()
            ask.launch(permission)
        }
    }
    fun systemPage(intent: Intent) {
        runCatching { activity.openPermissionSettings(intent) }.onFailure { details() }
    }

    val shape = RoundedCornerShape(18.dp)
    val panel = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline, shape)
    val requiredStatuses = statuses.values.filter { !it.optional }
    val (readyCount, totalRequired) = permissionSummaryCounts(statuses.values)

    PermissionSummaryCard(
        modifier = panel,
        readyCount = readyCount,
        totalRequired = totalRequired,
        statuses = requiredStatuses
    )

    if (firstLaunch) {
        Spacer(Modifier.height(10.dp))
        Text(
            "建议先开启「通知」和「闹钟和提醒」",
            Modifier.padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
    }

    Spacer(Modifier.height(14.dp))

    val requiredKeys = remember {
        buildList {
            add("通知")
            if (Build.VERSION.SDK_INT >= 34) add("全屏通知")
            add("闹钟和提醒")
            add("麦克风")
            add("忽略电池优化")
        }
    }

    Column(panel) {
        requiredKeys.forEachIndexed { index, name ->
            val status = statuses.getValue(name)
            val granted = status.ready
            val activate: () -> Unit = {
                when (name) {
                    "麦克风" -> if (granted) details() else request(Manifest.permission.RECORD_AUDIO)
                    "通知" -> if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        request(Manifest.permission.POST_NOTIFICATIONS)
                    else systemPage(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
                    "闹钟和提醒" -> systemPage(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri))
                    "全屏通知" -> if (Build.VERSION.SDK_INT >= 34) systemPage(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)) else details()
                    "忽略电池优化" -> systemPage(if (granted) Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        else Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri))
                }
            }
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            PermissionRow(
                name = name,
                icon = permissionIcon(name),
                visualState = if (granted) PermissionVisualState.READY else PermissionVisualState.PENDING,
                statusDescription = status.label,
                onClick = activate
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    Column(panel) {
        val audioStatus = statuses.getValue(audioPermissionName)
        PermissionRow(
            name = audioPermissionName,
            icon = permissionIcon(audioPermissionName),
            visualState = if (audioStatus.ready) PermissionVisualState.READY else PermissionVisualState.OPTIONAL,
            statusDescription = audioStatus.label
        ) {
            if (audioStatus.ready) details() else request(audioReadPermission)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        val ringStatus = statuses.getValue("闹钟响铃")
        PermissionRow(
            name = "闹钟响铃",
            icon = Icons.Outlined.NotificationsActive,
            visualState = if (ringStatus.ready) PermissionVisualState.MANUAL else PermissionVisualState.PENDING,
            statusDescription = ringStatus.label
        ) {
            activeDialog = PermissionGuideDialog.RING_CHANNEL
        }
        if (backgroundGuide != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            PermissionRow(
                name = backgroundGuide.title,
                icon = Icons.Outlined.Tune,
                visualState = PermissionVisualState.MANUAL,
                statusDescription = "需手动确认"
            ) {
                backgroundFallback = false
                activeDialog = PermissionGuideDialog.BACKGROUND
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClick = ::details)
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
            Icon(Icons.Outlined.Settings, null, Modifier.size(15.dp), tint = muted)
            Text("系统设置", color = muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp), tint = muted)
        }
    }
    Spacer(Modifier.height(20.dp))

    when (activeDialog) {
        PermissionGuideDialog.RING_CHANNEL -> {
            OemChecklistDialog(
                title = "闹钟响铃",
                icon = Icons.Outlined.NotificationsActive,
                pathHint = ringGuide.pathHint,
                steps = ringGuide.steps,
                manualPath = null,
                primaryLabel = "前往设置",
                onPrimary = {
                    activeDialog = null
                    systemPage(
                        Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName)
                            .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, RING_CHANNEL_ID)
                    )
                },
                onDismiss = { activeDialog = null }
            )
        }
        PermissionGuideDialog.BACKGROUND -> if (backgroundGuide != null) {
            OemChecklistDialog(
                title = backgroundGuide.title,
                icon = Icons.Outlined.Tune,
                pathHint = null,
                steps = backgroundGuide.steps,
                manualPath = if (backgroundFallback) backgroundGuide.manualPath else null,
                primaryLabel = if (backgroundFallback) "应用详情" else "前往设置",
                onPrimary = {
                    if (backgroundFallback) {
                        activeDialog = null
                        backgroundFallback = false
                        details()
                    } else {
                        val opened = OemSettingsNavigator.tryOpen(ctx, backgroundGuide.candidateIntents, activity::openPermissionSettings)
                        if (opened) {
                            activeDialog = null
                            backgroundFallback = false
                        } else {
                            backgroundFallback = true
                        }
                    }
                },
                onDismiss = {
                    activeDialog = null
                    backgroundFallback = false
                }
            )
        }
        null -> Unit
    }
}

@Composable
private fun permissionTint(status: PermissionStatus) = when {
    status.ready -> MaterialTheme.colorScheme.primary
    status.optional -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> Color(LocalAppTheme.current.pending)
}

private fun permissionIcon(name: String): ImageVector = when (name) {
    "通知" -> Icons.Outlined.Notifications
    "闹钟响铃" -> Icons.Outlined.NotificationsActive
    "闹钟和提醒" -> Icons.Outlined.Alarm
    "麦克风" -> Icons.Outlined.Mic
    "忽略电池优化" -> Icons.Outlined.BatteryChargingFull
    "全屏通知" -> Icons.Outlined.Fullscreen
    audioPermissionName -> Icons.Outlined.LibraryMusic
    else -> Icons.Outlined.Tune
}

@Composable
private fun PermissionSummaryCard(
    modifier: Modifier,
    readyCount: Int,
    totalRequired: Int,
    statuses: Collection<PermissionStatus>
) {
    val allReady = readyCount >= totalRequired
    val accent = MaterialTheme.colorScheme.primary
    val pending = Color(LocalAppTheme.current.pending)
    val tint = if (allReady) accent else pending
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier
            .clearAndSetSemantics {
                contentDescription = "必需权限已完成 $readyCount / $totalRequired 项"
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .background(tint.copy(alpha = 0.12f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (allReady) Icons.Outlined.VerifiedUser else Icons.Outlined.GppMaybe,
                        null,
                        Modifier.size(19.dp),
                        tint = tint
                    )
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        "$readyCount",
                        color = tint,
                        style = TextStyle(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    Text(
                        "/ $totalRequired",
                        Modifier.padding(bottom = 2.dp),
                        color = muted,
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        )
                    )
                }
            }
            Box(
                Modifier
                    .size(26.dp)
                    .background(tint.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (allReady) Icons.Outlined.Check else Icons.Outlined.ErrorOutline,
                    null,
                    Modifier.size(15.dp),
                    tint = tint
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            statuses.forEach { status ->
                Spacer(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .background(permissionTint(status), RoundedCornerShape(50))
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    name: String,
    icon: ImageVector,
    visualState: PermissionVisualState,
    statusDescription: String,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val pending = Color(LocalAppTheme.current.pending)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val leadingTint = if (visualState == PermissionVisualState.PENDING) pending else muted

    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                stateDescription = statusDescription
            }
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = leadingTint)
        Text(
            name,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        when (visualState) {
            PermissionVisualState.READY -> {
                Icon(Icons.Outlined.Check, null, Modifier.size(19.dp), tint = accent)
            }
            PermissionVisualState.PENDING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = pending)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = muted)
                }
            }
            PermissionVisualState.OPTIONAL -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Canvas(Modifier.size(16.dp)) {
                        drawCircle(
                            color = muted,
                            radius = size.minDimension / 2f - 1.5.dp.toPx(),
                            style = Stroke(
                                width = 1.6.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))
                            )
                        )
                    }
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = muted)
                }
            }
            PermissionVisualState.MANUAL -> {
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = muted)
            }
        }
    }
}

@Composable
private fun OemChecklistDialog(
    title: String,
    icon: ImageVector,
    pathHint: String?,
    steps: List<OemSettingStep>,
    manualPath: String?,
    primaryLabel: String,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val card = Color(theme.card)
    val background = Color(theme.background)
    val border = Color(theme.border)
    val accent = MaterialTheme.colorScheme.primary
    val pending = Color(theme.pending)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val foreground = MaterialTheme.colorScheme.onSurface

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(card)
                .border(1.dp, border, RoundedCornerShape(22.dp))
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, null, Modifier.size(18.dp), tint = accent)
                    }
                    Text(
                        title,
                        color = foreground,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!pathHint.isNullOrBlank()) {
                    Text(
                        pathHint,
                        Modifier
                            .background(background, RoundedCornerShape(7.dp))
                            .border(1.dp, border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        color = muted,
                        fontSize = 12.sp
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val listShape = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(listShape)
                        .background(background)
                        .border(1.dp, border, listShape)
                ) {
                    steps.forEachIndexed { index, step ->
                        if (index > 0) HorizontalDivider(color = border)
                        val actionDesc = when (step.action) {
                            OemSettingAction.ON -> "开启"
                            OemSettingAction.OFF -> "关闭"
                            OemSettingAction.MODE -> step.tag
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clearAndSetSemantics {
                                    contentDescription = "${step.label}，$actionDesc"
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                step.label,
                                Modifier.weight(1f).padding(end = 10.dp),
                                color = foreground,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            OemStepIndicator(step, accent, background, border, muted)
                        }
                    }
                }

                if (!manualPath.isNullOrBlank()) {
                    Text(
                        manualPath,
                        Modifier
                            .fillMaxWidth()
                            .background(pending.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                            .border(1.dp, pending.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        color = pending,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            HorizontalDivider(color = foreground.copy(alpha = 51 / 255f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = true),
                        role = Role.Button,
                        onClick = onPrimary
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(primaryLabel, color = accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            HorizontalDivider(color = foreground.copy(alpha = 51 / 255f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text("取消", color = muted, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun OemStepIndicator(
    step: OemSettingStep,
    accent: Color,
    background: Color,
    border: Color,
    muted: Color
) {
    when (step.action) {
        OemSettingAction.ON -> {
            Box(
                Modifier
                    .size(width = 36.dp, height = 20.dp)
                    .background(accent.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .border(1.dp, accent, RoundedCornerShape(50))
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Spacer(Modifier.size(14.dp).background(accent, CircleShape))
            }
        }
        OemSettingAction.OFF -> {
            Box(
                Modifier
                    .size(width = 36.dp, height = 20.dp)
                    .background(background, RoundedCornerShape(50))
                    .border(1.dp, border, RoundedCornerShape(50))
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Spacer(Modifier.size(14.dp).background(muted.copy(alpha = 0.65f), CircleShape))
            }
        }
        OemSettingAction.MODE -> {
            Text(
                step.tag,
                Modifier
                    .background(accent.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SystemAlarmVolume(horizontalPadding: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val manager = remember(ctx) { ctx.getSystemService(android.media.AudioManager::class.java) }
    val stream = android.media.AudioManager.STREAM_ALARM
    var current by remember { mutableIntStateOf(manager.getStreamVolume(stream)) }
    val minimum = manager.getStreamMinVolume(stream)
    val maximum = manager.getStreamMaxVolume(stream)
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) current = manager.getStreamVolume(stream)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val fixed = manager.isVolumeFixed || minimum == maximum
    val percent = if (maximum > minimum) ((current - minimum) * 100f / (maximum - minimum)).roundToInt() else 100
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .padding(horizontal = horizontalPadding, vertical = 4.dp)
            .semantics {
                contentDescription = if (fixed) "闹钟音量，系统固定 $percent%" else "闹钟音量 $percent%"
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                if (fixed) Icons.Outlined.Lock else Icons.AutoMirrored.Outlined.VolumeUp,
                null,
                Modifier.size(18.dp),
                tint = muted
            )
        }
        if (fixed) {
            Slider(
                value = current.toFloat(),
                onValueChange = {},
                enabled = false,
                valueRange = minimum.toFloat()..maximum.toFloat(),
                modifier = Modifier.weight(1f)
            )
        } else {
            PrototypeSlider(
                value = current.toFloat(),
                onValueChange = { value ->
                    val requested = value.roundToInt().coerceIn(minimum, maximum)
                    val result = writeAlarmVolume(
                        requested,
                        { manager.setStreamVolume(stream, it, 0) },
                        { manager.getStreamVolume(stream) }
                    )
                    current = result.first
                    if (!result.second)
                        android.widget.Toast.makeText(ctx, "系统未允许此音量", android.widget.Toast.LENGTH_SHORT).show()
                },
                valueRange = minimum.toFloat()..maximum.toFloat(),
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            "$percent%",
            Modifier.widthIn(min = 38.dp),
            color = if (fixed) muted else MaterialTheme.colorScheme.primary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End
        )
    }
}

internal fun writeAlarmVolume(requested: Int, write: (Int) -> Unit, read: () -> Int): Pair<Int, Boolean> {
    val accepted = try {
        write(requested)
        true
    } catch (_: SecurityException) {
        false
    }
    val actual = read()
    return actual to (accepted && actual == requested)
}
