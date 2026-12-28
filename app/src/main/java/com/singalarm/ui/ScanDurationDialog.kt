package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.singalarm.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun scanDurationRangeText(range: ScanDurationRange): String {
    val startText = ScanDurationRange.formatSeconds(range.minSec)
    val endText = range.maxSec?.let(ScanDurationRange::formatSeconds)
        ?: stringResource(R.string.library_scan_duration_unlimited)
    return "$startText – $endText"
}

private fun ScanDurationPreset.labelRes(): Int = when (this) {
    ScanDurationPreset.ALL -> R.string.library_scan_preset_all
    ScanDurationPreset.AT_LEAST_30S -> R.string.library_scan_preset_ge_30s
    ScanDurationPreset.ONE_TO_SIX_MIN -> R.string.library_scan_preset_1_6m
    ScanDurationPreset.THIRTY_SEC_TO_TEN_MIN -> R.string.library_scan_preset_30s_10m
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanDurationRangeDialog(
    range: ScanDurationRange,
    summary: ScanDurationSummary,
    onRangeUpdate: ((ScanDurationRange) -> ScanDurationRange) -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    val activePreset = range.matchedPreset()
    val rangeLabel = scanDurationRangeText(range)
    val canProceed = summary.newCount > 0

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_scan_range_title),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(theme.foreground)
                )

                // 快捷预设标签
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScanDurationPreset.entries.forEach { preset ->
                        val isSelected = preset == activePreset
                        val chipShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(
                                    if (isSelected) Color(theme.accent).copy(alpha = 0.18f)
                                    else Color(theme.background)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) Color(theme.accent) else Color(theme.border),
                                    shape = chipShape
                                )
                                .semantics { selected = isSelected }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = rememberSmoothIndication(accent = true),
                                    role = Role.Button
                                ) { onRangeUpdate { preset.range } }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = stringResource(preset.labelRes()),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) Color(theme.accent) else Color(theme.foreground)
                            )
                        }
                    }
                }

                // 实时区间与数量汇总
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(theme.background))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = rangeLabel,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    val summaryText = when {
                        summary.newCount > 0 && summary.skippedCount > 0 ->
                            stringResource(
                                R.string.library_scan_range_match_new_and_skipped,
                                summary.newCount,
                                summary.skippedCount
                            )
                        summary.newCount > 0 ->
                            stringResource(R.string.library_scan_range_match_new_only, summary.newCount)
                        summary.skippedCount > 0 ->
                            stringResource(R.string.library_scan_range_all_in_library, summary.skippedCount)
                        else ->
                            stringResource(R.string.library_scan_range_no_match)
                    }
                    Text(
                        text = summaryText,
                        fontSize = 13.sp,
                        color = if (canProceed) Color(theme.accent) else Color(theme.muted)
                    )
                }

                // 双滑块（1 秒精度粗调）
                Column(Modifier.fillMaxWidth()) {
                    RangeSlider(
                        value = range.toSliderRange(),
                        onValueChange = { sliderRange ->
                            val updated = ScanDurationRange.fromSlider(sliderRange.start, sliderRange.endInclusive)
                            onRangeUpdate { updated }
                        },
                        valueRange = ScanDurationRange.MIN_SEC.toFloat()..ScanDurationRange.SLIDER_UNLIMITED.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color(theme.accent),
                            activeTrackColor = Color(theme.accent),
                            inactiveTrackColor = Color(theme.border)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = ScanDurationRange.formatSeconds(ScanDurationRange.MIN_SEC),
                            fontSize = 11.sp,
                            color = Color(theme.muted),
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Text(
                            text = stringResource(R.string.library_scan_slider_max_label),
                            fontSize = 11.sp,
                            color = Color(theme.muted),
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }

                // 起止按秒微调器（点按 ±1s，长按连发）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(theme.background))
                ) {
                    DurationStepperRow(
                        label = stringResource(R.string.library_scan_min_duration),
                        valueText = ScanDurationRange.formatSeconds(range.minSec),
                        canDecrease = range.canDecreaseMin,
                        canIncrease = range.canIncreaseMin,
                        decreaseCd = stringResource(R.string.library_scan_min_decrease_cd),
                        increaseCd = stringResource(R.string.library_scan_min_increase_cd),
                        onStep = { delta -> onRangeUpdate { it.adjustMin(delta) } }
                    )
                    HorizontalDivider(color = Color(theme.border))
                    DurationStepperRow(
                        label = stringResource(R.string.library_scan_max_duration),
                        valueText = range.maxSec?.let(ScanDurationRange::formatSeconds)
                            ?: stringResource(R.string.library_scan_duration_unlimited),
                        canDecrease = range.canDecreaseMax,
                        canIncrease = range.canIncreaseMax,
                        decreaseCd = stringResource(R.string.library_scan_max_decrease_cd),
                        increaseCd = stringResource(R.string.library_scan_max_increase_cd),
                        onStep = { delta -> onRangeUpdate { it.adjustMax(delta) } }
                    )
                }
            }

            HorizontalDivider(color = Color(theme.border))
            Row(Modifier.fillMaxWidth().height(52.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button,
                            onClick = onDismiss
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.common_cancel),
                        color = Color(theme.muted),
                        fontSize = 16.sp
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(theme.border)))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            enabled = canProceed,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = true),
                            role = Role.Button,
                            onClick = onNext
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.library_scan_next_action),
                        color = if (canProceed) Color(theme.accent) else Color(theme.muted).copy(alpha = 0.4f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationStepperRow(
    label: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    decreaseCd: String,
    increaseCd: String,
    onStep: (Int) -> Unit
) {
    val theme = LocalAppTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = Color(theme.muted)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RepeatStepButton(
                symbol = "−",
                enabled = canDecrease,
                contentDesc = decreaseCd,
                onStep = { onStep(-1) }
            )
            Text(
                text = valueText,
                modifier = Modifier.widthIn(min = 56.dp),
                textAlign = TextAlign.Center,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(theme.foreground),
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            RepeatStepButton(
                symbol = "+",
                enabled = canIncrease,
                contentDesc = increaseCd,
                onStep = { onStep(1) }
            )
        }
    }
}

@Composable
private fun RepeatStepButton(
    symbol: String,
    enabled: Boolean,
    contentDesc: String,
    onStep: () -> Unit
) {
    val theme = LocalAppTheme.current
    val haptic = LocalHapticFeedback.current
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnStep by rememberUpdatedState(onStep)

    Box(
        modifier = Modifier
            .size(44.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = contentDesc
                if (!enabled) disabled()
                onClick {
                    if (latestEnabled) {
                        latestOnStep()
                        true
                    } else false
                }
            }
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled) {
                            waitForUpOrCancellation()
                            return@awaitEachGesture
                        }
                        var repeating = false
                        val repeatJob = launch {
                            delay(350L)
                            repeating = true
                            var ticks = 0
                            while (latestEnabled) {
                                latestOnStep()
                                ticks++
                                delay(if (ticks < 15) 65L else 35L)
                            }
                        }
                        var releasedInside = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            val inBounds = change.position.x in 0f..size.width.toFloat() &&
                                change.position.y in 0f..size.height.toFloat()
                            if (!inBounds) break
                            if (!change.pressed) {
                                releasedInside = true
                                break
                            }
                        }
                        repeatJob.cancel()
                        if (releasedInside && !repeating && latestEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnStep()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (enabled) Color(theme.card) else Color(theme.card).copy(alpha = 0.4f)
                )
                .border(
                    width = 1.dp,
                    color = if (enabled) Color(theme.border) else Color(theme.border).copy(alpha = 0.4f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = symbol,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) Color(theme.accent) else Color(theme.muted).copy(alpha = 0.35f)
            )
        }
    }
}

@Composable
internal fun ScanImportConfirmDialog(
    range: ScanDurationRange,
    summary: ScanDurationSummary,
    onBackToRange: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    val rangeLabel = scanDurationRangeText(range)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_scan_confirm_title),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(theme.foreground)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(theme.background))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.library_scan_confirm_range, rangeLabel),
                        fontSize = 14.sp,
                        color = Color(theme.muted),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = stringResource(R.string.library_scan_confirm_new_count, summary.newCount),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground)
                    )
                    if (summary.skippedCount > 0) {
                        Text(
                            text = stringResource(R.string.library_scan_confirm_skipped_note, summary.skippedCount),
                            fontSize = 13.sp,
                            color = Color(theme.muted)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(theme.border))
            Row(Modifier.fillMaxWidth().height(52.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button,
                            onClick = onBackToRange
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.library_scan_back_to_range),
                        color = Color(theme.muted),
                        fontSize = 16.sp
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(theme.border)))
                val canConfirm = summary.newCount > 0
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            enabled = canConfirm,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = true),
                            role = Role.Button,
                            onClick = onConfirm
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.library_scan_confirm_import_action),
                        color = if (canConfirm) Color(theme.accent) else Color(theme.muted).copy(alpha = 0.4f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
