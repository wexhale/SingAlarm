package com.singalarm.ui

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.singalarm.R
import com.singalarm.data.*
import com.singalarm.ui.onboarding.*
import kotlinx.coroutines.launch

internal fun durationLabel(n: Int) = if (n % 60 == 0) "${n / 60} 分钟" else "$n 秒"

internal fun durationLabel(context: Context, n: Int): String =
    if (n % 60 == 0) context.getString(R.string.duration_minutes, n / 60)
    else context.getString(R.string.duration_seconds, n)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrototypeSlider(value: Float, onValueChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier) {
    val theme = LocalAppTheme.current
    Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, modifier = modifier.fillMaxWidth().height(44.dp),
        thumb = { Spacer(Modifier.size(16.dp).background(ProtoAccent, CircleShape)) },
        track = { state ->
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color(theme.border), CircleShape)) {
                Spacer(Modifier.fillMaxWidth(((state.value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f))
                    .fillMaxHeight().background(ProtoAccent, CircleShape))
            }
        })
}

private enum class LabelEditMode { ADD, EDIT, DELETE }

@Composable
internal fun LabelPage(draft: Alarm, update: (Alarm) -> Unit, close: () -> Unit) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val prefs = remember { Prefs.shared(ctx) }
    val repository = remember(ctx) { AlarmRepository(ctx) }
    val dao = remember(ctx) { Store.get(ctx).dao() }
    val alarms by dao.observeAlarms().collectAsState(emptyList())
    var saved by remember { mutableStateOf(prefs.getStringSet("labels", emptySet()).orEmpty().toSet()) }
    val names = (saved + alarms.map { it.label } + draft.label).filter { it.isNotBlank() }.distinct()
    var mode by rememberSaveable { mutableStateOf<LabelEditMode?>(null) }
    var target by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun commit() {
        val value = if (mode == LabelEditMode.DELETE) "" else input.trim()
        if (busy || (mode != LabelEditMode.DELETE && value.isEmpty())) return
        val previous = target
        val adding = mode == LabelEditMode.ADD
        busy = true
        scope.launch {
            try {
                if (previous.isNotBlank()) {
                    repository.renameOrDeleteLabel(previous, value.ifEmpty { null })
                }
                saved = (names.toSet() - previous + value).filter { it.isNotBlank() }.toSet()
                prefs.edit().putStringSet("labels", saved).apply()
                if (adding || previous == draft.label) update(draft.copy(label = value))
                mode = null
            } finally { busy = false }
        }
    }
    val labelOnboardingRegistry = remember { OnboardingRegistry() }
    val labelOnboardingStore = remember(prefs) { OnboardingStore(SharedPrefsOnboardingPreferences(prefs)) }
    var labelOnboardingVersion by remember { mutableIntStateOf(0) }
    var labelOnboardingStepIndex by remember { mutableIntStateOf(0) }
    val labelOnboardingSteps = remember(labelOnboardingVersion, labelOnboardingRegistry.availableIds) {
        if (labelOnboardingStore.shouldShow(OnboardingPageKey.LABEL, isBlockedByDialog = false)) {
            labelOnboardingStore.resolveSteps(OnboardingPageKey.LABEL, labelOnboardingRegistry.availableIds)
        } else emptyList()
    }
    val finishLabelOnboarding: () -> Unit = {
        labelOnboardingStore.markSeen(OnboardingPageKey.LABEL)
        labelOnboardingVersion++
    }
    SideEffect {
        labelOnboardingRegistry.onActionCompleted = { completedStepId ->
            if (labelOnboardingSteps.isNotEmpty()) {
                val safeIdx = labelOnboardingStepIndex.coerceIn(0, labelOnboardingSteps.lastIndex)
                if (labelOnboardingSteps[safeIdx].stepId == completedStepId) {
                    if (safeIdx >= labelOnboardingSteps.lastIndex) finishLabelOnboarding()
                    else labelOnboardingStepIndex = safeIdx + 1
                }
            }
        }
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalOnboardingRegistry provides labelOnboardingRegistry) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(ProtoBackground)) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                SmoothIconButton(close) {
                    Icon(SingAlarmIcons.ChevronLeft, stringResource(R.string.common_back), Modifier.size(SingAlarmIconSize.TopBarBack), tint = NormalIconTint)
                }
                Text(stringResource(R.string.editor_label_title), Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                SmoothIconButton({
                    target = ""; input = ""; mode = LabelEditMode.ADD
                    labelOnboardingRegistry.notifyAction(OnboardingCatalog.TARGET_LABEL_ADD)
                }, modifier = Modifier.onboardingTarget(OnboardingCatalog.TARGET_LABEL_ADD), accent = true) {
                    Icon(SingAlarmIcons.Add, stringResource(R.string.label_add_cd), Modifier.size(SingAlarmIconSize.TopBarAction), tint = NormalIconTint)
                }
            }
            HorizontalDivider(color = Color(theme.border))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp)
                .onboardingTarget(OnboardingCatalog.TARGET_LABEL_LIST)
                .clip(RoundedCornerShape(14.dp)), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                val rows: List<String?> = listOf("") + names + if (mode == LabelEditMode.ADD) listOf(null) else emptyList()
                rows.forEach { name ->
                    val editing = (name == null && mode == LabelEditMode.ADD) ||
                        (name != null && name.isNotEmpty() && name == target && (mode == LabelEditMode.EDIT || mode == LabelEditMode.DELETE))
                    Row(Modifier.fillMaxWidth().background(Color(theme.card)).heightIn(min = 58.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (editing) {
                            if (mode == LabelEditMode.DELETE) Text(stringResource(R.string.label_delete_confirm, name.orEmpty()), Modifier.weight(1f))
                            else OutlinedTextField(input, { input = it.take(60) }, Modifier.weight(1f), singleLine = true,
                                placeholder = { Text(stringResource(R.string.label_name_placeholder)) })
                            val (commitSpin, triggerCommit) = rememberWindUpConfirm { commit() }
                            SmoothIconButton(triggerCommit, enabled = !busy, accent = true) {
                                WindUpCheckIcon(stringResource(R.string.common_confirm), size = 30.dp, spinTrigger = commitSpin, alpha = if (busy) .38f else 1f)
                            }
                            SmoothIconButton({ mode = null }) { Icon(SingAlarmIcons.ChevronLeft, stringResource(R.string.common_cancel), tint = NormalIconTint) }
                        } else if (name != null) {
                            val displayName = name.ifEmpty { stringResource(R.string.label_none) }
                            Text(
                                displayName + if (draft.label == name) "  ✓" else "",
                                Modifier.weight(1f).clickable { update(draft.copy(label = name)); close() }.padding(vertical = 15.dp)
                            )
                            if (name.isNotEmpty()) {
                                SmoothIconButton({ target = name; input = name; mode = LabelEditMode.EDIT }) {
                                    Icon(SingAlarmIcons.Edit, stringResource(R.string.label_rename_cd, name), tint = NormalIconTint)
                                }
                                SmoothIconButton({ target = name; mode = LabelEditMode.DELETE }) {
                                    Icon(SingAlarmIcons.Delete, stringResource(R.string.label_delete_cd, name), tint = NormalIconTint)
                                }
                            }
                        }
                    }
                }
            }
        }
        OnboardingOverlay(
            visible = labelOnboardingSteps.isNotEmpty(),
            steps = labelOnboardingSteps,
            stepIndex = labelOnboardingStepIndex,
            registry = labelOnboardingRegistry,
            onStepChange = { labelOnboardingStepIndex = it },
            onComplete = finishLabelOnboarding,
            onSkipPage = finishLabelOnboarding,
            onDisableAll = {
                labelOnboardingStore.disableAll()
                labelOnboardingVersion++
            }
        )
        }
        }
    }
}

@Composable
internal fun TimingSheet(draft: Alarm, snooze: Boolean, apply: (Alarm) -> Unit, close: () -> Unit) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val initial = if (snooze) draft.snoozeSeconds else draft.durationSeconds
    val times = remember(initial) { val base = (30..60).toList() + (1..30).map { it * 60 }; if (initial in base) base else base + initial }
    var seconds by rememberSaveable { mutableIntStateOf(initial) }
    var count by rememberSaveable { mutableIntStateOf(draft.snoozeCount) }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Spacer(
                Modifier.matchParentSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = close
                )
            )
            Column(Modifier.fillMaxWidth().background(Color(theme.card), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).padding(bottom = 20.dp)) {
                Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmoothIconButton(close) {
                        Icon(SingAlarmIcons.ChevronLeft, stringResource(R.string.common_back), Modifier.size(SingAlarmIconSize.TopBarBack), tint = NormalIconTint)
                    }
                    Text(
                        stringResource(if (snooze) R.string.editor_snooze_label else R.string.editor_ring_duration_label),
                        Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold
                    )
                    val (applySpin, triggerApply) = rememberWindUpConfirm {
                        apply(if (snooze) draft.copy(snoozeSeconds = seconds, snoozeCount = count) else draft.copy(durationSeconds = seconds))
                    }
                    SmoothIconButton(triggerApply, accent = true) {
                        WindUpCheckIcon(stringResource(R.string.common_apply), size = 32.dp, spinTrigger = applySpin)
                    }
                }
                HorizontalDivider(color = Color(theme.border))
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TimingWheel(
                        stringResource(if (snooze) R.string.timing_interval else R.string.timing_duration),
                        times.indexOf(initial), times.size, Modifier.weight(1f),
                        { i -> if (i <= 30) ctx.getString(R.string.duration_seconds, times[i]) else durationLabel(ctx, times[i]) },
                        { seconds = times[it] }
                    )
                    if (snooze) TimingWheel(
                        stringResource(R.string.timing_repeat_count),
                        draft.snoozeCount, maxOf(10, draft.snoozeCount) + 1, Modifier.weight(1f),
                        { ctx.getString(R.string.count_times, it) },
                        { count = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun TimingWheel(caption: String, initial: Int, count: Int, modifier: Modifier, label: (Int) -> String, change: (Int) -> Unit) {
    val theme = LocalAppTheme.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(caption, color = Color(theme.muted))
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
            Spacer(Modifier.fillMaxWidth().height(44.dp).background(Color(theme.gradientStart), RoundedCornerShape(12.dp)))
            WheelPicker(initial, count, 44.dp, modifier = Modifier.fillMaxWidth(), change = change) { i, selected ->
                Text(label(i), color = if (i == selected) ProtoAccent else Color(theme.muted),
                    fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
