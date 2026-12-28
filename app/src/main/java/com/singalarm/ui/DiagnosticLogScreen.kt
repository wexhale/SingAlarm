package com.singalarm.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.singalarm.R
import com.singalarm.system.DiagnosticIssueTag
import com.singalarm.system.DiagnosticLog
import com.singalarm.system.DiagnosticLogStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@StringRes
private fun issueTagLabelRes(tag: DiagnosticIssueTag): Int = when (tag) {
    DiagnosticIssueTag.LOCKSCREEN_NOT_FULLSCREEN -> R.string.diag_issue_lockscreen
    DiagnosticIssueTag.BACKGROUND_NO_RING -> R.string.diag_issue_background
    DiagnosticIssueTag.SINGING_MIC_ISSUE -> R.string.diag_issue_mic
    DiagnosticIssueTag.CRASH -> R.string.diag_issue_crash
    DiagnosticIssueTag.OTHER -> R.string.diag_issue_other
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "${bytes} B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}

@Composable
internal fun DiagnosticLogScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme = LocalAppTheme.current
    val cardColor = MaterialTheme.colorScheme.surface
    val borderColor = MaterialTheme.colorScheme.outline
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val foreground = MaterialTheme.colorScheme.onSurface
    val cardShape = RoundedCornerShape(16.dp)

    var enabled by remember { mutableStateOf(DiagnosticLog.isEnabled(ctx)) }
    var stats by remember { mutableStateOf(DiagnosticLogStats(0, 0L)) }
    var previewLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedTag by rememberSaveable { mutableStateOf(DiagnosticIssueTag.BACKGROUND_NO_RING) }
    var userNote by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    suspend fun reload() {
        val loaded = withContext(Dispatchers.IO) {
            DiagnosticLog.stats(ctx) to DiagnosticLog.readLines(ctx, 40).reversed()
        }
        stats = loaded.first
        previewLines = loaded.second
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.diag_intro),
            color = muted,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )

        // Toggle + Stats card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardColor)
                .border(1.dp, borderColor, cardShape)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Switch) {
                        val next = !enabled
                        enabled = next
                        scope.launch(Dispatchers.IO) {
                            DiagnosticLog.setEnabled(ctx, next)
                            reload()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.diag_enable_title),
                        color = foreground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.diag_stats, stats.entryCount, formatBytes(stats.sizeBytes)),
                        color = muted,
                        fontSize = 12.sp
                    )
                }
                SingSwitch(checked = enabled, onCheckedChange = null)
            }
        }

        // Issue tag & optional note
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardColor)
                .border(1.dp, borderColor, cardShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                stringResource(R.string.diag_issue_tag_title),
                color = foreground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiagnosticIssueTag.entries.forEach { tag ->
                    val selected = tag == selectedTag
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (selected) accent else borderColor,
                                RoundedCornerShape(50)
                            )
                            .clickable(role = Role.RadioButton) { selectedTag = tag }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            stringResource(issueTagLabelRes(tag)),
                            color = if (selected) accent else muted,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
            OutlinedTextField(
                value = userNote,
                onValueChange = { if (it.length <= 200) userNote = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.diag_note_label)) },
                placeholder = { Text(stringResource(R.string.diag_note_placeholder)) },
                singleLine = false,
                maxLines = 3
            )
        }

        // Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SmoothButton(
                onClick = {
                    if (busy) return@SmoothButton
                    busy = true
                    scope.launch {
                        runCatching {
                            val file = withContext(Dispatchers.IO) {
                                val report = DiagnosticLog.buildReport(ctx, selectedTag, userNote)
                                DiagnosticLog.exportReportFile(ctx, report)
                            }
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.diag_share_subject))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(share, ctx.getString(R.string.diag_share_chooser)))
                        }.onFailure {
                            Toast.makeText(ctx, ctx.getString(R.string.diag_export_failed), Toast.LENGTH_SHORT).show()
                        }
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.diag_share_button), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SmoothOutlinedButton(
                onClick = {
                    if (busy) return@SmoothOutlinedButton
                    busy = true
                    scope.launch {
                        runCatching {
                            val report = withContext(Dispatchers.IO) {
                                DiagnosticLog.buildReport(ctx, selectedTag, userNote)
                            }
                            val cm = ctx.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("SingAlarm Diagnostics", report))
                            Toast.makeText(ctx, ctx.getString(R.string.diag_copied_toast), Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(ctx, ctx.getString(R.string.diag_export_failed), Toast.LENGTH_SHORT).show()
                        }
                        busy = false
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.diag_copy_button), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Clear button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.diag_recent_title),
                color = muted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
            SmoothTextButton(
                onClick = { confirmClear = true },
                enabled = stats.entryCount > 0 && !busy
            ) {
                Text(stringResource(R.string.diag_clear_button), color = MaterialTheme.colorScheme.error)
            }
        }

        // Recent log lines preview
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardColor)
                .border(1.dp, borderColor, cardShape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (previewLines.isEmpty()) {
                Text(
                    stringResource(R.string.diag_empty),
                    color = muted,
                    fontSize = 12.5.sp
                )
            } else {
                previewLines.forEach { line ->
                    Text(
                        line,
                        color = if (line.contains("[ERROR]") || line.contains("[CRASH]")) MaterialTheme.colorScheme.error
                        else if (line.contains("[WARN]")) Color(theme.pending)
                        else muted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.diag_clear_confirm_title)) },
            text = { Text(stringResource(R.string.diag_clear_confirm_msg)) },
            confirmButton = {
                SmoothTextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        withContext(Dispatchers.IO) { DiagnosticLog.clear(ctx) }
                        reload()
                        Toast.makeText(ctx, ctx.getString(R.string.diag_cleared_toast), Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text(stringResource(R.string.diag_clear_button), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                SmoothTextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}
