package com.singalarm.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import com.singalarm.data.RingtoneEdit
import java.io.Serializable
import java.util.UUID

internal data class RingRequest(
    val target: String,
    val previous: String,
    val id: String = UUID.randomUUID().toString(),
    val background: Boolean = false,
    val saved: Boolean = false
) : Serializable

internal fun ringtoneEdit(request: RingRequest?, changed: Boolean): RingtoneEdit = when {
    request?.background == true && !request.saved ->
        RingtoneEdit.Background(request.id, request.target, request.previous)
    changed -> RingtoneEdit.Select
    else -> RingtoneEdit.Keep
}

internal enum class AnalysisPanel { ASK, PROGRESS, HANDOFF, CANCEL, READY, FAILED }

@Composable
internal fun RingtoneAnalysisDialog(
    panel: AnalysisPanel, name: String, background: Boolean, progress: Int?, detail: String,
    show: (AnalysisPanel?) -> Unit, start: () -> Unit, cancel: () -> Unit,
    use: () -> Unit, handoff: () -> Unit, currentDefault: String? = null
) {
    val resume = { show(AnalysisPanel.PROGRESS) }
    val close = { show(null) }
    val stop = DialogAction("取消分析", cancel)
    when (panel) {
        AnalysisPanel.ASK -> SingAlarmDialog("该歌曲尚未分析，跟唱闹钟需要先分析旋律",
            listOf(DialogAction("去分析", start), DialogAction("取消", close)), close)
        AnalysisPanel.PROGRESS -> AlertDialog(
            onDismissRequest = { show(AnalysisPanel.CANCEL) },
            title = { Text(if (progress == null) "《${name}》等待分析" else "正在分析《${name}》") },
            text = {
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Column {
                    val percent = progress.coerceIn(0, 100)
                    Text("$percent%")
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { if (background) close() else show(AnalysisPanel.HANDOFF) }) {
                    Text(if (background) "返回铃声列表" else "后台分析")
                }
            },
            dismissButton = { TextButton(onClick = cancel) { Text(stop.label) } }
        )
        AnalysisPanel.HANDOFF -> SingAlarmDialog(if (currentDefault == null) "分析期间，此闹钟将使用默认铃声。分析完成后会自动换成《${name}》。"
            else "分析期间继续使用《${currentDefault}》，成功后默认铃声会自动换成《${name}》。",
            listOf(DialogAction("转入后台", handoff), DialogAction("留在当前页", resume)), resume)
        AnalysisPanel.CANCEL -> SingAlarmDialog("取消分析？", listOf(DialogAction("继续分析", resume), stop), resume)
        AnalysisPanel.READY -> SingAlarmDialog(if (currentDefault == null) "《${name}》分析完成，设为此闹钟的铃声？"
            else "《${name}》分析完成，设为默认铃声？",
            listOf(DialogAction("使用这首歌", use), DialogAction("暂不使用", cancel)), cancel)
        AnalysisPanel.FAILED -> SingAlarmDialog("分析失败：" + detail.ifBlank { "无法读取音频" },
            listOf(DialogAction("重试", start), DialogAction("返回选歌", cancel)), cancel)
    }
}
