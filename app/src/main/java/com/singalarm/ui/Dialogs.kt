package com.singalarm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 统一操作弹窗：深色圆角卡片、标题、分隔线、竖排强调色按钮（主操作在上、取消在下）。 */
internal data class DialogAction(val label: String, val action: () -> Unit)

@Composable
internal fun SingAlarmDialog(title: String, actions: List<DialogAction>, onDismiss: () -> Unit) =
    SingAlarmDialog(title, actions, {}, onDismiss)

@Composable
internal fun SingAlarmDialog(title: String, actions: List<DialogAction>,
    body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, onDismiss: () -> Unit) {
    val theme = LocalAppTheme.current
    val card = Color(theme.card)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties()) {
        Column(Modifier.fillMaxWidth().background(card, RoundedCornerShape(22.dp))) {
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
                    Modifier.fillMaxWidth().height(56.dp).clickable { item.action() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(item.label, color = ProtoAccent, fontSize = 17.sp)
                }
            }
        }
    }
}
