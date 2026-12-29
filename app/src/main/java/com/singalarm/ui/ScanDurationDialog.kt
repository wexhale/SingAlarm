package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.singalarm.R

internal fun scanDurationRangeSymbolText(range: ScanDurationRange): String {
    val startText = ScanDurationRange.formatSeconds(range.minSec)
    val endText = range.maxSec?.let(ScanDurationRange::formatSeconds) ?: "∞"
    return "$startText – $endText"
}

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
    val rangeLabel = scanDurationRangeSymbolText(range)
    val canProceed = summary.newCount > 0
    val cancelCd = stringResource(R.string.common_cancel)
    val nextCd = stringResource(R.string.library_scan_next_action)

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
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_scan_range_title),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(theme.foreground)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Small),
                        tint = Color(theme.accent)
                    )
                    Text(
                        text = rangeLabel,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Small),
                        tint = if (canProceed) Color(theme.accent) else Color(theme.muted)
                    )
                    Text(
                        text = if (canProceed) {
                            stringResource(R.string.library_scan_match_new_count, summary.newCount)
                        } else {
                            stringResource(R.string.library_scan_match_none)
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (canProceed) Color(theme.accent) else Color(theme.muted),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    if (summary.skippedCount > 0) {
                        Text(
                            text = "·  ${stringResource(R.string.library_scan_skipped_compact, summary.skippedCount)}",
                            fontSize = 14.sp,
                            color = Color(theme.muted),
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }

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
            }

            HorizontalDivider(color = Color(theme.border))
            Row(Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button,
                            onClick = onDismiss
                        )
                        .semantics { contentDescription = cancelCd },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.AlarmCancel,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = Color(theme.pending)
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
                        )
                        .semantics { contentDescription = nextCd },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = if (canProceed) Color(theme.accent) else Color(theme.muted).copy(alpha = 0.35f)
                    )
                }
            }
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
    val rangeLabel = scanDurationRangeSymbolText(range)
    val canConfirm = summary.newCount > 0
    val backCd = stringResource(R.string.library_scan_back_to_range)
    val confirmCd = stringResource(R.string.library_scan_confirm_import_action)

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
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(theme.accent).copy(alpha = 0.14f))
                            .border(1.dp, Color(theme.accent).copy(alpha = 0.36f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = SingAlarmIcons.LibraryMusic,
                            contentDescription = null,
                            modifier = Modifier.size(SingAlarmIconSize.Medium),
                            tint = Color(theme.accent)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.library_scan_confirm_new_count, summary.newCount),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(theme.foreground),
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        if (summary.skippedCount > 0) {
                            Text(
                                text = "·  ${stringResource(R.string.library_scan_skipped_compact, summary.skippedCount)}",
                                fontSize = 15.sp,
                                color = Color(theme.muted),
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Small),
                        tint = Color(theme.accent)
                    )
                    Text(
                        text = rangeLabel,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            HorizontalDivider(color = Color(theme.border))
            Row(Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberSmoothIndication(accent = false),
                            role = Role.Button,
                            onClick = onBackToRange
                        )
                        .semantics { contentDescription = backCd },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = SingAlarmIcons.ChevronLeft,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = Color(theme.pending)
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(theme.border)))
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
                        )
                        .semantics { contentDescription = confirmCd },
                    contentAlignment = Alignment.Center
                ) {
                    WindUpCheckIcon(
                        contentDescription = null,
                        size = 28.dp,
                        alpha = if (canConfirm) 1f else 0.35f
                    )
                }
            }
        }
    }
}
