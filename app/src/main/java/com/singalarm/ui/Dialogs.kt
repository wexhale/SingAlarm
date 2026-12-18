package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.singalarm.data.Track
import com.singalarm.data.formatDuration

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
internal fun LibraryImportDialog(onScan: () -> Unit, onFile: () -> Unit, onDismiss: () -> Unit) {
    LibraryMenuDialog("导入音频", onDismiss = onDismiss) {
        LibraryMenuGroup {
            LibraryMenuRow("一键导入本地音频", Icons.Outlined.LibraryMusic, "扫描本机音频，重复的自动跳过", onClick = onScan)
            HorizontalDivider(color = Color(LocalAppTheme.current.border))
            LibraryMenuRow("从本地文件导入", Icons.Outlined.FolderOpen, "手动选择单个音频文件", onClick = onFile)
        }
    }
}

@Composable
internal fun LibraryTrackMenu(track: Track, onAction: (TrackMenuAction) -> Unit, onDismiss: () -> Unit) {
    val theme = LocalAppTheme.current
    val subtitle = track.artist.ifBlank { "本地音频" } + " · " + formatDuration(track.durationMs)
    LibraryMenuDialog(track.name, subtitle, onDismiss) {
        buildTrackMenuGroups(track).forEach { (group, actions) ->
            val danger = group == TrackMenuGroup.DELETE
            Text(group.label, color = if (danger) DialogDanger else Color(theme.muted), fontSize = 13.sp)
            LibraryMenuGroup {
                actions.forEachIndexed { index, action ->
                    if (index > 0) HorizontalDivider(color = Color(theme.border))
                    LibraryMenuRow(action.label, action.menuIcon(), danger = danger) { onAction(action) }
                }
            }
        }
    }
}

private fun TrackMenuAction.menuIcon(): ImageVector = when (this) {
    TrackMenuAction.DEFAULT -> Icons.Outlined.Alarm
    TrackMenuAction.TRIAL -> Icons.Outlined.Mic
    TrackMenuAction.RENAME -> Icons.Outlined.Edit
    TrackMenuAction.REANALYZE -> Icons.Outlined.Refresh
    TrackMenuAction.ANALYZE -> Icons.Outlined.GraphicEq
    TrackMenuAction.CANCEL_ANALYSIS -> Icons.Outlined.Close
    TrackMenuAction.DELETE_ANALYSIS -> Icons.Outlined.DeleteOutline
    TrackMenuAction.REMOVE -> Icons.Outlined.Delete
}

@Composable
private fun LibraryMenuDialog(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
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
            HorizontalDivider(color = Color(theme.border))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = rememberSmoothIndication(accent = true),
                    onClick = onDismiss
                ),
                contentAlignment = Alignment.Center
            ) {
                Text("取消", color = Color(theme.accent), fontSize = 16.sp)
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
        Icon(icon, null, Modifier.size(20.dp), tint = if (danger) DialogDanger else Color(theme.accent))
        Column {
            Text(label, fontSize = 16.sp, color = if (danger) DialogDanger else Color(theme.foreground))
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Color(theme.muted))
        }
    }
}
