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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.*
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.system.AppLanguage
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
import com.singalarm.ui.onboarding.OnboardingCatalog
import com.singalarm.ui.onboarding.onboardingTarget
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal const val BRAND_LAUNCH_ANIMATION_KEY = "brandLaunchAnimation"

internal object SettingsRanges {
    val durationSeconds = 5..60
    val percent = 0..100
}

@Composable
internal fun Settings(recognition: Boolean, alarms: List<Alarm>, tracks: List<Track>, defaultUri: String, open: (AppPage) -> Unit, vibrate: (Boolean) -> Unit, onResetOnboarding: () -> Unit = {}) {
    val ctx = LocalContext.current
    val prefs = Prefs.shared(ctx)
    val snapshot = SingingSettings.read(prefs::getInt)
    val theme = LocalAppTheme.current
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    var confirmResetOnboarding by remember { mutableStateOf(false) }
    var pickingLanguage by rememberSaveable { mutableStateOf(false) }
    var currentLanguage by remember(ctx) { mutableStateOf(AppLanguage.current(ctx)) }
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
                Icon(icon, null, Modifier.size(SingAlarmIconSize.Medium), tint = NormalIconTint)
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
                Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Medium), tint = muted)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
    heading(stringResource(R.string.settings_section_recognition))
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_RECOGNITION)) {
        RecognitionCard(prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds), snapshot) {
            open(AppPage.RECOGNITION)
        }
    }
    Spacer(Modifier.height(sectionGap))
    heading(stringResource(R.string.settings_section_sound))
    Spacer(Modifier.height(8.dp))
    card {
        val ringtoneName = ringtoneDisplayName(ctx, defaultUri, tracks)
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_LIBRARY)) {
            link(
                label = stringResource(R.string.settings_ringtone_library),
                icon = SingAlarmIcons.LibraryMusic,
                labelContentDescription = stringResource(R.string.settings_ringtone_library_cd, ringtoneName),
                trailingExtra = {
                    Text(
                        ringtoneName,
                        modifier = Modifier.widthIn(max = 150.dp),
                        color = muted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            ) { open(AppPage.LIBRARY) }
        }
        divider()
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_ALARM_VOLUME)) {
            SystemAlarmVolume(rowPadding)
        }
        divider()
        val allOn = alarms.isNotEmpty() && alarms.all { it.vibration }
        val vibration = if (alarms.isEmpty()) prefs.getBoolean("vibration", true) else allOn
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_VIBRATION)) {
            item(
                label = stringResource(R.string.settings_vibration),
                icon = SingAlarmIcons.Vibration,
                interaction = Modifier
                    .alpha(if (alarms.isNotEmpty()) 1f else 0.42f)
                    .toggleable(
                        value = vibration,
                        enabled = alarms.isNotEmpty(),
                        role = Role.Switch,
                        onValueChange = { confirm = it }
                    ),
                labelContentDescription = stringResource(R.string.settings_vibration_all_cd)
            ) {
                SingSwitch(checked = vibration, onCheckedChange = null)
            }
        }
    }
    Spacer(Modifier.height(sectionGap))
    heading(stringResource(R.string.settings_section_experience))
    Spacer(Modifier.height(8.dp))
    card {
        val themeSweep = LocalThemeSweepController.current
        fun triggerThemeSwitch(target: AppTheme) {
            if (themeSweep != null) themeSweep.switchTheme(target)
            else Prefs.dpSettings(ctx).edit().putString(AppTheme.KEY, target.id).apply()
        }
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_THEME)) {
            item(stringResource(R.string.settings_theme), SingAlarmIcons.Palette, Modifier, labelContentDescription = stringResource(R.string.settings_theme_cd)) {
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
                            triggerThemeSwitch(option)
                        }
                    }
                }
            }
        }
        divider()
        val currentLanguageLabel = currentLanguage.label(ctx)
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_LANGUAGE)) {
            link(
                label = stringResource(R.string.language_label),
                icon = SingAlarmIcons.Language,
                labelContentDescription = stringResource(R.string.language_cd, currentLanguageLabel),
                trailingExtra = {
                    Text(
                        currentLanguageLabel,
                        modifier = Modifier.widthIn(max = 150.dp),
                        color = muted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            ) { pickingLanguage = true }
        }
        divider()
        var animationEnabled by remember(prefs) { mutableStateOf(brandAnimationEnabled(prefs)) }
        var selectedStyle by remember(prefs) { mutableStateOf(LaunchStyle.saved(prefs)) }
        var draftStyle by rememberSaveable { mutableStateOf(selectedStyle) }
        var pickingStyle by rememberSaveable { mutableStateOf(false) }
        var previewStyle by remember { mutableStateOf<LaunchStyle?>(null) }
        val selectedStyleLabel = stringResource(selectedStyle.labelRes)
        val splashRowCd = if (animationEnabled) stringResource(R.string.settings_splash_style_cd, selectedStyleLabel)
            else stringResource(R.string.settings_splash_enable_cd)
        val splashSwitchCd = stringResource(R.string.settings_splash_switch_cd)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_SPLASH).padding(horizontal = rowPadding),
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
                        contentDescription = splashRowCd
                    },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    Icon(SingAlarmIcons.Animation, null, Modifier.size(SingAlarmIconSize.Medium), tint = NormalIconTint)
                }
                Text(
                    stringResource(R.string.settings_splash),
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (animationEnabled) {
                    Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Medium), tint = accent)
                }
            }
            SingSwitch(
                checked = animationEnabled,
                onCheckedChange = { enabled ->
                    prefs.edit().putBoolean(BRAND_LAUNCH_ANIMATION_KEY, enabled).apply()
                    animationEnabled = enabled
                },
                modifier = Modifier.semantics { contentDescription = splashSwitchCd }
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
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_PREVIEW)) {
            link(stringResource(R.string.settings_preview), SingAlarmIcons.GpsFixed, labelContentDescription = stringResource(R.string.settings_preview_cd)) { open(AppPage.PREVIEW) }
        }
        divider()
        val pending = pendingPermissionCount(permissionStatuses().values)
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_PERMISSIONS)) {
            link(
                label = stringResource(R.string.settings_permissions),
                icon = SingAlarmIcons.Shield,
                labelContentDescription = if (pending == 0) stringResource(R.string.settings_permissions_ok_cd)
                    else stringResource(R.string.settings_permissions_pending_cd, pending),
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
            ) { open(AppPage.PERMISSIONS) }
        }
        divider()
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_DIAGNOSTICS)) {
            link(stringResource(R.string.settings_diagnostics), SingAlarmIcons.ErrorOutline, labelContentDescription = stringResource(R.string.page_diagnostics)) { open(AppPage.DIAGNOSTICS) }
        }
        divider()
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_ABOUT)) {
            link(stringResource(R.string.settings_about), SingAlarmIcons.Info, labelContentDescription = stringResource(R.string.about_header_title)) { open(AppPage.ABOUT) }
        }
        divider()
        Box(Modifier.fillMaxWidth().onboardingTarget(OnboardingCatalog.TARGET_SETTINGS_REPLAY)) {
            link(
                stringResource(R.string.settings_replay_onboarding),
                SingAlarmIcons.Refresh,
                labelContentDescription = stringResource(R.string.settings_replay_onboarding_cd)
            ) { confirmResetOnboarding = true }
        }
    }
    Spacer(Modifier.height(20.dp))
    if (pickingLanguage) {
        LanguagePickerDialog(
            current = currentLanguage,
            onSelect = { chosen ->
                pickingLanguage = false
                if (chosen != currentLanguage) {
                    currentLanguage = chosen
                    AppLanguage.apply(ctx, chosen)
                }
            },
            onDismiss = { pickingLanguage = false }
        )
    }
    confirm?.let { enabling ->
        VibrationConfirmDialog(
            enabling = enabling,
            onConfirm = { confirm = null; vibrate(enabling) },
            onDismiss = { confirm = null }
        )
    }
    if (confirmResetOnboarding) {
        AlertDialog(
            onDismissRequest = { confirmResetOnboarding = false },
            title = { Text(stringResource(R.string.settings_replay_onboarding_confirm_title)) },
            text = { Text(stringResource(R.string.settings_replay_onboarding_confirm_msg)) },
            confirmButton = {
                SmoothTextButton({
                    confirmResetOnboarding = false
                    onResetOnboarding()
                    android.widget.Toast.makeText(
                        ctx,
                        ctx.getString(R.string.settings_replay_onboarding_done_toast),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }) { Text(stringResource(R.string.common_confirm)) }
            },
            dismissButton = {
                SmoothTextButton({ confirmResetOnboarding = false }, accent = false) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun LanguagePickerDialog(
    current: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val border = Color(theme.border)
    val foreground = Color(theme.foreground)
    val muted = Color(theme.muted)
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(Color(theme.card))
                .border(1.dp, border, shape)
        ) {
            Text(
                stringResource(R.string.language_dialog_title),
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp),
                color = foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(theme.background))
                    .border(1.dp, border, RoundedCornerShape(14.dp))
                    .selectableGroup()
            ) {
                AppLanguage.entries.forEachIndexed { index, lang ->
                    if (index > 0) HorizontalDivider(color = border)
                    val selected = lang == current
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(lang) }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            lang.label(ctx),
                            color = if (selected) accent else foreground,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (selected) {
                            Icon(SingAlarmIcons.Check, null, Modifier.size(SingAlarmIconSize.Medium), tint = accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = foreground.copy(alpha = 51 / 255f))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.common_cancel), color = muted, fontSize = 16.sp)
            }
        }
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
    val optionLabel = stringResource(option.labelRes)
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
            .semantics { contentDescription = optionLabel },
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
                    val styleLabel = stringResource(style.labelRes)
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
                            .semantics { contentDescription = styleLabel },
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
                    val styleLabel = stringResource(style.labelRes)
                    val cardCd = stringResource(if (active) R.string.launch_style_preview_cd else R.string.launch_style_switch_cd, styleLabel)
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
                                contentDescription = cardCd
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
                            Icon(SingAlarmIcons.Fullscreen, null, Modifier.size(SingAlarmIconSize.Medium), tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            // Bottom: full-width 3D wind-up key confirm button (system back / scrim dismisses)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val btnShape = RoundedCornerShape(16.dp)
                val confirmInteraction = remember { MutableInteractionSource() }
                val (spinTrigger, triggerConfirm) = rememberWindUpConfirm {
                    onConfirm(styles[pagerState.currentPage])
                }
                val doneCd = stringResource(R.string.common_done)
                Box(
                    Modifier.fillMaxWidth().height(48.dp)
                        .clip(btnShape)
                        .background(Color(theme.background))
                        .border(1.dp, accent.copy(alpha = 0.45f), btnShape)
                        .clickable(
                            interactionSource = confirmInteraction,
                            indication = rememberSmoothIndication(accent = true),
                            role = Role.Button,
                            onClick = triggerConfirm
                        )
                        .semantics { contentDescription = doneCd },
                    contentAlignment = Alignment.Center
                ) {
                    WindUpCheckIcon(
                        contentDescription = null,
                        size = 32.dp,
                        spinTrigger = spinTrigger
                    )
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
    val minLabel = stringResource(R.string.recognition_volume_min)
    val volumeText = if (settings.volume == 0) minLabel else "${settings.volume}%"
    val cardCd = stringResource(R.string.recognition_card_cd, duration, volumeText, settings.pitch)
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
                contentDescription = cardCd
            }
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val iconShape = RoundedCornerShape(13.dp)
            Box(Modifier.size(40.dp).background(Color(theme.gradientStart), iconShape)
                .border(1.dp, Color(theme.border), iconShape), contentAlignment = Alignment.Center) {
                Icon(SingAlarmIcons.Mic, null, Modifier.size(SingAlarmIconSize.Medium), tint = NormalIconTint)
            }
            Text(stringResource(R.string.settings_section_recognition), Modifier.weight(1f), color = foreground, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
            Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Medium), tint = muted)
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
                        Icon(icon, null, Modifier.size(SingAlarmIconSize.Medium), tint = NormalIconTint)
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
            metric(SingAlarmIcons.Timer, duration.toString(), "s", durationProgress)
            Spacer(Modifier.width(1.dp).height(28.dp).background(Color(theme.border)))
            metric(
                icon = SingAlarmIcons.VolumeUp,
                value = if (settings.volume == 0) minLabel else settings.volume.toString(),
                unit = if (settings.volume == 0) "" else "%",
                progress = settings.volume / 100f,
                smallValue = settings.volume == 0
            )
            Spacer(Modifier.width(1.dp).height(28.dp).background(Color(theme.border)))
            metric(SingAlarmIcons.MusicNote, settings.pitch.toString(), "%", settings.pitch / 100f)
        }
    }
}

internal data class PermissionStatus(
    val ready: Boolean,
    val optional: Boolean = false,
    @androidx.annotation.StringRes val labelRes: Int = when {
        ready -> R.string.perm_state_granted
        optional -> R.string.perm_state_optional
        else -> R.string.perm_state_denied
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

private enum class PermissionKey(@androidx.annotation.StringRes val labelRes: Int) {
    NOTIFICATIONS(R.string.perm_notifications),
    FULL_SCREEN(R.string.perm_full_screen),
    EXACT_ALARM(R.string.perm_exact_alarm),
    MICROPHONE(R.string.perm_microphone),
    BATTERY(R.string.perm_battery),
    RING_CHANNEL(R.string.perm_ring_channel),
    AUDIO_MEDIA(R.string.perm_audio_media),
    STORAGE(R.string.perm_storage)
}

private val audioPermissionKey get() = if (Build.VERSION.SDK_INT >= 33) PermissionKey.AUDIO_MEDIA else PermissionKey.STORAGE

private val audioReadPermission get() =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
private fun permissionStatuses(refresh: Int = 0): Map<PermissionKey, PermissionStatus> {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return remember(ctx, resumed, refresh) {
        val access = com.singalarm.system.AlarmAccess.states(ctx)
        val granted = com.singalarm.system.PermissionGrantState.GRANTED
        val notifications = ctx.getSystemService(NotificationManager::class.java)
        val importance = notifications.ensureRingChannel(ctx).importance
        buildMap {
            put(PermissionKey.NOTIFICATIONS, PermissionStatus(access.notifications == granted))
            if (Build.VERSION.SDK_INT >= 34) put(PermissionKey.FULL_SCREEN, PermissionStatus(access.fullScreen == granted))
            put(PermissionKey.EXACT_ALARM, PermissionStatus(access.exact == granted))
            put(PermissionKey.MICROPHONE, PermissionStatus(access.microphone == granted))
            put(PermissionKey.BATTERY, PermissionStatus(access.battery == granted))
            put(PermissionKey.RING_CHANNEL, PermissionStatus(importance != NotificationManager.IMPORTANCE_NONE, labelRes = when (importance) {
                NotificationManager.IMPORTANCE_NONE -> R.string.perm_importance_none
                NotificationManager.IMPORTANCE_MIN -> R.string.perm_importance_min
                NotificationManager.IMPORTANCE_LOW -> R.string.perm_importance_low
                NotificationManager.IMPORTANCE_DEFAULT -> R.string.perm_importance_default
                NotificationManager.IMPORTANCE_HIGH -> R.string.perm_importance_high
                NotificationManager.IMPORTANCE_MAX -> R.string.perm_importance_max
                else -> R.string.perm_importance_check
            }))
            put(audioPermissionKey, PermissionStatus(
                ready = ctx.checkSelfPermission(audioReadPermission) == PackageManager.PERMISSION_GRANTED,
                optional = true
            ))
        }
    }
}

@Composable
internal fun Permissions(firstLaunch: Boolean, onOpenDiagnostics: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val activity = ctx as com.singalarm.MainActivity
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { revision++ }
    val statuses = permissionStatuses(revision)
    val uri = Uri.parse("package:${ctx.packageName}")
    val family = OemCompatibility.detectFamily(Build.MANUFACTURER, Build.BRAND)
    val ringGuide = remember(family) { OemCompatibility.ringChannelGuide(family) }
    val backgroundGuide = remember(family, ctx) { OemCompatibility.backgroundGuide(family, ctx.packageName) }
    var activeDialog by rememberSaveable { mutableStateOf<PermissionGuideDialog?>(null) }
    var backgroundFallback by rememberSaveable { mutableStateOf(false) }

    fun details() {
        runCatching { activity.openPermissionSettings(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
            .onFailure { android.widget.Toast.makeText(ctx, ctx.getString(R.string.perm_open_settings_failed_toast), android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun request(permission: String) {
        val prefs = Prefs.shared(ctx)
        val asked = "requested:$permission"
        if (prefs.getBoolean(asked, false) && !activity.shouldShowRequestPermissionRationale(permission)) {
            details()
        } else {
            prefs.edit().putBoolean(asked, true).apply()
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
            stringResource(R.string.perm_first_launch_hint),
            Modifier.padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
    }

    Spacer(Modifier.height(14.dp))

    val requiredKeys = remember {
        buildList {
            add(PermissionKey.NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 34) add(PermissionKey.FULL_SCREEN)
            add(PermissionKey.EXACT_ALARM)
            add(PermissionKey.MICROPHONE)
            add(PermissionKey.BATTERY)
        }
    }

    Column(panel) {
        requiredKeys.forEachIndexed { index, key ->
            val status = statuses.getValue(key)
            val granted = status.ready
            val activate: () -> Unit = {
                when (key) {
                    PermissionKey.MICROPHONE -> if (granted) details() else request(Manifest.permission.RECORD_AUDIO)
                    PermissionKey.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        request(Manifest.permission.POST_NOTIFICATIONS)
                    else systemPage(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
                    PermissionKey.EXACT_ALARM -> systemPage(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri))
                    PermissionKey.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34) systemPage(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, uri)) else details()
                    PermissionKey.BATTERY -> systemPage(if (granted) Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        else Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri))
                    else -> details()
                }
            }
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            PermissionRow(
                name = stringResource(key.labelRes),
                icon = permissionIcon(key),
                visualState = if (granted) PermissionVisualState.READY else PermissionVisualState.PENDING,
                statusDescription = stringResource(status.labelRes),
                onClick = activate
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    Column(panel) {
        val audioStatus = statuses.getValue(audioPermissionKey)
        PermissionRow(
            name = stringResource(audioPermissionKey.labelRes),
            icon = permissionIcon(audioPermissionKey),
            visualState = if (audioStatus.ready) PermissionVisualState.READY else PermissionVisualState.OPTIONAL,
            statusDescription = stringResource(audioStatus.labelRes)
        ) {
            if (audioStatus.ready) details() else request(audioReadPermission)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        val ringStatus = statuses.getValue(PermissionKey.RING_CHANNEL)
        PermissionRow(
            name = stringResource(PermissionKey.RING_CHANNEL.labelRes),
            icon = SingAlarmIcons.NotificationsActive,
            visualState = if (ringStatus.ready) PermissionVisualState.MANUAL else PermissionVisualState.PENDING,
            statusDescription = stringResource(ringStatus.labelRes)
        ) {
            activeDialog = PermissionGuideDialog.RING_CHANNEL
        }
        if (backgroundGuide != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            PermissionRow(
                name = stringResource(backgroundGuide.titleRes),
                icon = SingAlarmIcons.Tune,
                visualState = PermissionVisualState.MANUAL,
                statusDescription = stringResource(R.string.perm_state_manual)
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
            Icon(SingAlarmIcons.Settings, null, Modifier.size(SingAlarmIconSize.Small), tint = NormalIconTint)
            Text(stringResource(R.string.perm_system_settings), color = muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Small), tint = muted)
        }
    }
    if (onOpenDiagnostics != null) {
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onOpenDiagnostics)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                Icon(SingAlarmIcons.ErrorOutline, null, Modifier.size(SingAlarmIconSize.Small), tint = NormalIconTint)
                Text(stringResource(R.string.perm_diagnostics_shortcut), color = muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Small), tint = muted)
            }
        }
    }
    Spacer(Modifier.height(20.dp))

    when (activeDialog) {
        PermissionGuideDialog.RING_CHANNEL -> {
            OemChecklistDialog(
                title = stringResource(PermissionKey.RING_CHANNEL.labelRes),
                icon = SingAlarmIcons.NotificationsActive,
                pathHint = ringGuide.pathHintRes?.let { stringResource(it) },
                steps = ringGuide.steps,
                manualPath = null,
                primaryLabel = stringResource(R.string.perm_go_settings),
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
                title = stringResource(backgroundGuide.titleRes),
                icon = SingAlarmIcons.Tune,
                pathHint = null,
                steps = backgroundGuide.steps,
                manualPath = if (backgroundFallback) stringResource(backgroundGuide.manualPathRes) else null,
                primaryLabel = stringResource(if (backgroundFallback) R.string.perm_app_details else R.string.perm_go_settings),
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

private fun permissionIcon(key: PermissionKey): ImageVector = when (key) {
    PermissionKey.NOTIFICATIONS -> SingAlarmIcons.Notifications
    PermissionKey.RING_CHANNEL -> SingAlarmIcons.NotificationsActive
    PermissionKey.EXACT_ALARM -> SingAlarmIcons.Alarm
    PermissionKey.MICROPHONE -> SingAlarmIcons.Mic
    PermissionKey.BATTERY -> SingAlarmIcons.BatteryChargingFull
    PermissionKey.FULL_SCREEN -> SingAlarmIcons.Fullscreen
    PermissionKey.AUDIO_MEDIA, PermissionKey.STORAGE -> SingAlarmIcons.LibraryMusic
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
    val summaryCd = stringResource(R.string.perm_summary_cd, readyCount, totalRequired)

    Column(
        modifier
            .clearAndSetSemantics {
                contentDescription = summaryCd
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
                        .size(40.dp)
                        .background(tint.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (allReady) SingAlarmIcons.VerifiedUser else SingAlarmIcons.GppMaybe,
                        null,
                        Modifier.size(SingAlarmIconSize.Large),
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
                    .size(34.dp)
                    .background(tint.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (allReady) SingAlarmIcons.Check else SingAlarmIcons.ErrorOutline,
                    null,
                    Modifier.size(SingAlarmIconSize.Medium),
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
        Icon(icon, null, Modifier.size(SingAlarmIconSize.Medium), tint = leadingTint)
        Text(
            name,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (visualState) {
                PermissionVisualState.READY -> {
                    Icon(SingAlarmIcons.Check, null, Modifier.size(SingAlarmIconSize.Medium), tint = accent)
                }
                PermissionVisualState.PENDING -> {
                    Icon(SingAlarmIcons.ErrorOutline, null, Modifier.size(SingAlarmIconSize.Medium), tint = pending)
                }
                PermissionVisualState.OPTIONAL -> {
                    Canvas(Modifier.size(SingAlarmIconSize.Medium)) {
                        val radius = size.minDimension * (8.2f / 24f)
                        val strokeWidth = size.minDimension * (1.75f / 24f)
                        val segment = (2f * kotlin.math.PI.toFloat() * radius) / 8f
                        val dash = segment * 0.36f
                        drawCircle(
                            color = muted,
                            radius = radius,
                            style = Stroke(
                                width = strokeWidth,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, segment - dash))
                            )
                        )
                    }
                }
                PermissionVisualState.MANUAL -> {
                    Spacer(Modifier.size(SingAlarmIconSize.Medium))
                }
            }
            if (visualState == PermissionVisualState.READY) {
                Spacer(Modifier.size(SingAlarmIconSize.Medium))
            } else {
                Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Medium), tint = muted)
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
                    Modifier.weight(1f).padding(end = if (!pathHint.isNullOrBlank()) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, null, Modifier.size(SingAlarmIconSize.Medium), tint = accent)
                    }
                    Text(
                        title,
                        modifier = Modifier.weight(1f, fill = false),
                        color = foreground,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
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
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                        val stepLabel = stringResource(step.labelRes)
                        val actionDesc = when (step.action) {
                            OemSettingAction.ON -> stringResource(R.string.common_on)
                            OemSettingAction.OFF -> stringResource(R.string.common_off)
                            OemSettingAction.MODE -> if (step.tagRes != 0) stringResource(step.tagRes) else ""
                        }
                        val stepCd = stringResource(R.string.perm_step_cd, stepLabel, actionDesc)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clearAndSetSemantics {
                                    contentDescription = stepCd
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stepLabel,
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
                Text(stringResource(R.string.common_cancel), color = muted, fontSize = 16.sp)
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
                if (step.tagRes != 0) stringResource(step.tagRes) else "",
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
    val volumeCd = stringResource(if (fixed) R.string.settings_alarm_volume_fixed_cd else R.string.settings_alarm_volume_cd, percent)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .padding(horizontal = horizontalPadding, vertical = 4.dp)
            .semantics {
                contentDescription = volumeCd
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                if (fixed) SingAlarmIcons.Lock else SingAlarmIcons.VolumeUp,
                null,
                Modifier.size(SingAlarmIconSize.Medium),
                tint = if (fixed) muted else NormalIconTint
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
                        android.widget.Toast.makeText(ctx, ctx.getString(R.string.settings_alarm_volume_denied_toast), android.widget.Toast.LENGTH_SHORT).show()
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
