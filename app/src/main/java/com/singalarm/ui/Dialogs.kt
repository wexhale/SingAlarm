package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.singalarm.R
import com.singalarm.data.Track
import com.singalarm.data.formatDuration
import com.singalarm.data.localizedArtist
import com.singalarm.data.localizedName

private val DialogDanger = Color(0xFFFF8A80)

/** 统一操作弹窗：深色圆角卡片、标题、分隔线、竖排强调色按钮（主操作在上、取消在下）。 */
internal data class DialogAction(val label: String, val danger: Boolean, val action: () -> Unit) {
    constructor(label: String, action: () -> Unit) : this(label, false, action)
}

@Composable
internal fun SingAlarmDialog(title: String, actions: List<DialogAction>, onDismiss: () -> Unit) =
    SingAlarmDialog(title, actions, {}, onDismiss)

@Composable
internal fun SingAlarmDialog(title: String, actions: List<DialogAction>,
    body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, onDismiss: () -> Unit) {
    val theme = LocalAppTheme.current
    val card = Color(theme.card)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties()) {
        val shape = RoundedCornerShape(22.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(card, shape)) {
            Text(
                title,
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
                color = Color(theme.foreground),
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            body()
            actions.forEach { item ->
                HorizontalDivider(color = Color(theme.foreground).copy(alpha = 51 / 255f))
                Box(
                    Modifier.fillMaxWidth().height(56.dp).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = !item.danger)
                    ) { item.action() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(item.label, color = if (item.danger) DialogDanger else ProtoAccent, fontSize = 17.sp)
                }
            }
        }
    }
}

@Composable
internal fun AlarmSwitchDialog(
    timeText: String,
    skipped: Boolean,
    onToggleSkip: () -> Unit,
    onTurnOff: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        SingAlarmIcons.Alarm,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = Color(theme.accent)
                    )
                    Text(
                        timeText,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground),
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                LibraryMenuGroup {
                    LibraryMenuRow(
                        label = stringResource(if (skipped) R.string.alarm_switch_restore_once else R.string.alarm_switch_skip_once),
                        icon = if (skipped) SingAlarmIcons.Refresh else SingAlarmIcons.Snooze,
                        onClick = onToggleSkip
                    )
                    HorizontalDivider(color = Color(theme.border))
                    LibraryMenuRow(
                        label = stringResource(R.string.alarm_switch_turn_off),
                        icon = SingAlarmIcons.AlarmOff,
                        danger = true,
                        onClick = onTurnOff
                    )
                }
            }
            HorizontalDivider(color = Color(theme.border))
            Box(
                Modifier.fillMaxWidth().height(54.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = false),
                    onClick = onDismiss
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    SingAlarmIcons.AlarmCancel,
                    contentDescription = stringResource(R.string.common_cancel),
                    modifier = Modifier.size(26.dp),
                    tint = Color(theme.muted)
                )
            }
        }
    }
}

@Composable
internal fun RestoreSingingDialog(
    canReanalyze: Boolean,
    onReanalyze: () -> Unit,
    onChooseSong: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    val badgeTint = Color(theme.pending)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(40.dp)
                            .clip(CircleShape)
                            .background(badgeTint.copy(alpha = 0.14f))
                            .border(1.dp, badgeTint.copy(alpha = 0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (canReanalyze) SingAlarmIcons.GraphicEq else SingAlarmIcons.MusicOff,
                            contentDescription = null,
                            modifier = Modifier.size(SingAlarmIconSize.Medium),
                            tint = badgeTint
                        )
                    }
                    Text(
                        stringResource(
                            if (canReanalyze) R.string.alarm_restore_singing_reanalyze
                            else R.string.alarm_restore_singing_missing
                        ),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(theme.foreground),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LibraryMenuGroup {
                    if (canReanalyze) {
                        LibraryMenuRow(
                            label = stringResource(R.string.alarm_action_reanalyze),
                            icon = SingAlarmIcons.Refresh,
                            onClick = onReanalyze
                        )
                        HorizontalDivider(color = Color(theme.border))
                    }
                    LibraryMenuRow(
                        label = stringResource(R.string.alarm_action_choose_analyzed),
                        icon = SingAlarmIcons.LibraryMusic,
                        onClick = onChooseSong
                    )
                }
            }
            HorizontalDivider(color = Color(theme.border))
            Box(
                Modifier.fillMaxWidth().height(54.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = false),
                    role = Role.Button,
                    onClick = onDismiss
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    SingAlarmIcons.AlarmCancel,
                    contentDescription = stringResource(R.string.common_cancel),
                    modifier = Modifier.size(26.dp),
                    tint = Color(theme.muted)
                )
            }
        }
    }
}

@Composable
internal fun VibrationConfirmDialog(
    enabling: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    val iconTint = if (enabling) Color(theme.accent) else DialogDanger
    val (spinTrigger, triggerConfirm) = rememberWindUpConfirm { onConfirm() }
    val confirmCd = stringResource(if (enabling) R.string.settings_confirm_enable else R.string.settings_confirm_disable)
    val cancelCd = stringResource(R.string.common_cancel)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier.size(48.dp)
                        .clip(CircleShape)
                        .background(iconTint.copy(alpha = 0.14f))
                        .border(1.dp, iconTint.copy(alpha = 0.36f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        SingAlarmIcons.Vibration,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = iconTint
                    )
                }
                Text(
                    stringResource(
                        if (enabling) R.string.settings_vibration_enable_confirm
                        else R.string.settings_vibration_disable_confirm
                    ),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(theme.foreground),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HorizontalDivider(color = Color(theme.border))
            Row(Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = false),
                        role = Role.Button,
                        onClick = onDismiss
                    ).semantics { contentDescription = cancelCd },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        SingAlarmIcons.AlarmCancel,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = Color(theme.pending)
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(theme.border)))
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = true),
                        role = Role.Button,
                        onClick = triggerConfirm
                    ).semantics { contentDescription = confirmCd },
                    contentAlignment = Alignment.Center
                ) {
                    WindUpCheckIcon(
                        contentDescription = null,
                        size = 30.dp,
                        spinTrigger = spinTrigger
                    )
                }
            }
        }
    }
}

@Composable
internal fun LibraryImportDialog(onScan: () -> Unit, onFile: () -> Unit, onDismiss: () -> Unit) {
    LibraryMenuDialog(stringResource(R.string.library_import_audio), showCancel = false, onDismiss = onDismiss) {
        LibraryMenuGroup {
            LibraryMenuRow(stringResource(R.string.library_import_scan), SingAlarmIcons.LibraryMusic, onClick = onScan)
            HorizontalDivider(color = Color(LocalAppTheme.current.border))
            LibraryMenuRow(stringResource(R.string.library_import_pick_file), SingAlarmIcons.FolderOpen, onClick = onFile)
        }
    }
}

@Composable
internal fun LibraryTrackMenu(track: Track, onAction: (TrackMenuAction) -> Unit, onDismiss: () -> Unit) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val subtitle = track.localizedArtist(ctx) + " · " + formatDuration(track.durationMs)
    LibraryMenuDialog(track.localizedName(ctx), subtitle, onDismiss) {
        buildTrackMenuGroups(track).forEach { (group, actions) ->
            val danger = group == TrackMenuGroup.DELETE
            Text(stringResource(group.labelRes), color = if (danger) DialogDanger else Color(theme.muted), fontSize = 13.sp)
            LibraryMenuGroup {
                actions.forEachIndexed { index, action ->
                    if (index > 0) HorizontalDivider(color = Color(theme.border))
                    LibraryMenuRow(stringResource(trackMenuActionLabelRes(action, track)), action.menuIcon(), danger = danger) { onAction(action) }
                }
            }
        }
    }
}

private fun TrackMenuAction.menuIcon(): ImageVector = when (this) {
    TrackMenuAction.DEFAULT -> SingAlarmIcons.Alarm
    TrackMenuAction.TRIAL -> SingAlarmIcons.Mic
    TrackMenuAction.RENAME -> SingAlarmIcons.Edit
    TrackMenuAction.CUT -> SingAlarmIcons.ContentCut
    TrackMenuAction.REANALYZE -> SingAlarmIcons.Refresh
    TrackMenuAction.ANALYZE -> SingAlarmIcons.GraphicEq
    TrackMenuAction.CANCEL_ANALYSIS -> SingAlarmIcons.Remove
    TrackMenuAction.DELETE_ANALYSIS -> SingAlarmIcons.Delete
    TrackMenuAction.REMOVE -> SingAlarmIcons.Delete
}

@Composable
private fun LibraryMenuDialog(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    showCancel: Boolean = true,
    content: @Composable () -> Unit
) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(shape).background(Color(theme.card))
            .border(1.dp, Color(theme.border), shape)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontSize = 20.sp, color = Color(theme.foreground), fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = Color(theme.muted),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                content()
            }
            if (showCancel) {
                HorizontalDivider(color = Color(theme.border))
                Box(
                    Modifier.fillMaxWidth().height(52.dp).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = true),
                        onClick = onDismiss
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.common_cancel), color = Color(theme.accent), fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun LibraryMenuGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(LocalAppTheme.current.background))) {
        content()
    }
}

@Composable
private fun LibraryMenuRow(
    label: String,
    icon: ImageVector,
    subtitle: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val theme = LocalAppTheme.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(SingAlarmIconSize.Medium), tint = if (danger) DialogDanger else Color(theme.accent))
        Column {
            Text(label, fontSize = 16.sp, color = if (danger) DialogDanger else Color(theme.foreground))
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Color(theme.muted))
        }
    }
}
