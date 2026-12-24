package com.singalarm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.singalarm.R
import com.singalarm.data.RingtoneEdit
import com.singalarm.data.TrackErrorCode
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
    val ctx = LocalContext.current
    val resume = { show(AnalysisPanel.PROGRESS) }
    val close = { show(null) }
    val stop = DialogAction(stringResource(R.string.track_action_cancel_analysis), cancel)
    when (panel) {
        AnalysisPanel.ASK -> SingAlarmDialog(
            stringResource(R.string.analysis_ask_title),
            listOf(
                DialogAction(stringResource(R.string.analysis_ask_go), start),
                DialogAction(stringResource(R.string.common_cancel), close)
            ),
            close
        )
        AnalysisPanel.PROGRESS -> AlertDialog(
            onDismissRequest = { show(AnalysisPanel.CANCEL) },
            title = {
                Text(
                    if (progress == null) stringResource(R.string.analysis_progress_queued_title, name)
                    else stringResource(R.string.analysis_progress_running_title, name)
                )
            },
            text = {
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Column {
                    val percent = progress.coerceIn(0, 100)
                    Text("$percent%")
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                SmoothTextButton(onClick = { if (background) close() else show(AnalysisPanel.HANDOFF) }) {
                    Text(stringResource(if (background) R.string.analysis_back_to_list else R.string.analysis_run_background))
                }
            },
            dismissButton = { SmoothTextButton(onClick = cancel, accent = false) { Text(stop.label) } }
        )
        AnalysisPanel.HANDOFF -> SingAlarmDialog(
            if (currentDefault == null) stringResource(R.string.analysis_handoff_alarm_message, name)
            else stringResource(R.string.analysis_handoff_default_message, currentDefault, name),
            listOf(
                DialogAction(stringResource(R.string.analysis_handoff_confirm), handoff),
                DialogAction(stringResource(R.string.analysis_handoff_stay), resume)
            ),
            resume
        )
        AnalysisPanel.CANCEL -> SingAlarmDialog(
            stringResource(R.string.analysis_cancel_title),
            listOf(DialogAction(stringResource(R.string.analysis_cancel_continue), resume), stop),
            resume
        )
        AnalysisPanel.READY -> SingAlarmDialog(
            if (currentDefault == null) stringResource(R.string.analysis_ready_alarm_title, name)
            else stringResource(R.string.analysis_ready_default_title, name),
            listOf(
                DialogAction(stringResource(R.string.analysis_ready_use), use),
                DialogAction(stringResource(R.string.analysis_ready_skip), cancel)
            ),
            cancel
        )
        AnalysisPanel.FAILED -> {
            val resolvedDetail = TrackErrorCode.resolveMessage(ctx, detail.ifBlank { TrackErrorCode.READ_AUDIO_FAILED })
            SingAlarmDialog(
                stringResource(R.string.analysis_failed_title, resolvedDetail),
                listOf(
                    DialogAction(stringResource(R.string.common_retry), start),
                    DialogAction(stringResource(R.string.analysis_failed_back), cancel)
                ),
                cancel
            )
        }
    }
}
