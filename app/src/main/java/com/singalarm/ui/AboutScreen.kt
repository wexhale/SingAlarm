package com.singalarm.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

private const val feedbackEmail = "F_bearing@outlook.com"

private enum class AboutItem(val label: String, val icon: ImageVector) {
    Help("帮助与使用说明", Icons.Outlined.HelpOutline),
    Feedback("意见反馈", Icons.Outlined.Email),
    Privacy("隐私说明", Icons.Outlined.Lock),
    Licenses("开源许可", Icons.Outlined.Description)
}

@Composable
internal fun AboutHeader(back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back) { Icon(Icons.Outlined.ChevronLeft, "返回") }
        Text("关于 SingAlarm", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun AboutScreen() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }
    val icon = remember(context) {
        runCatching { context.packageManager.getApplicationIcon(context.packageName).toBitmap().asImageBitmap() }
            .getOrNull()
    }
    var detail by rememberSaveable { mutableStateOf<AboutItem?>(null) }
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            icon?.let {
                val shape = RoundedCornerShape(25)
                Image(it, null, Modifier.fillMaxWidth(0.2f).aspectRatio(1f)
                    .shadow(10.dp, shape, clip = false, ambientColor = colors.primary,
                        spotColor = colors.primary)
                    .clip(shape).border(1.dp, colors.outlineVariant, shape))
                Spacer(Modifier.height(16.dp))
            }
            Text("SingAlarm", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Surface(shape = RoundedCornerShape(50), color = colors.secondaryContainer) {
                Text(version?.let { "版本 $it" } ?: "版本未知",
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Text("唱对了，才算真正醒来", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp), color = colors.primary,
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("把闹钟变成一段必须由你完成的旋律。SingAlarm 提取歌曲旋律，跟随你的歌声判断音高与节奏，让清晨的第一次开口成为醒来的开始。",
                Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
    Spacer(Modifier.height(20.dp))
    Surface(shape = MaterialTheme.shapes.large, color = colors.surface) {
        Column {
            AboutItem.values().forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp))
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                    if (item == AboutItem.Feedback) {
                        val subject = Uri.encode("SingAlarm 问题反馈（" + (version ?: "版本未知") + "）")
                        try {
                            context.startActivity(Intent(Intent.ACTION_SENDTO,
                                Uri.parse("mailto:$feedbackEmail?subject=$subject")))
                        } catch (_: ActivityNotFoundException) {
                            detail = item
                        }
                    } else detail = item
                }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(item.icon, null, tint = colors.primary)
                    Text(item.label, Modifier.weight(1f))
                    Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
    detail?.let { item ->
        if (item == AboutItem.Feedback) {
            AlertDialog(onDismissRequest = { detail = null }, title = { Text("未找到邮件客户端") },
                text = { Text(feedbackEmail) }, confirmButton = {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(feedbackEmail))
                        detail = null
                    }) { Text("复制邮箱") }
                }, dismissButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
        } else key(item) { DetailSheet(item) { detail = null } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSheet(item: AboutItem, close: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs = remember(item, assets) {
        when (item) {
            AboutItem.Help -> listOf(
                "在闹钟页点右上角的加号，设置响铃时间和重复日期。",
                "点「铃声」，选择已完成旋律分析的歌曲。打开「跟唱闹钟」，设置有效跟唱秒数并保存。",
                "响铃时滑动开始跟唱，按提示允许使用麦克风。跟着旋律唱，累计达到设定的有效时长后闹钟会关闭。"
            )
            AboutItem.Privacy -> listOf("跟唱时，SingAlarm 使用麦克风在手机上实时判断旋律是否匹配。日常闹钟跟唱不会保存或上传录音。在预览中手动开启『试唱录制』后，录音和匹配记录会保存在手机上。")
            AboutItem.Licenses -> buildList {
                for (file in listOf("Components.txt", "Notices.txt", "Oxanium-OFL.txt")) {
                    if (file == "Oxanium-OFL.txt") add("Oxanium 2.000 · SIL Open Font License 1.1")
                    assets.open("licenses/$file").bufferedReader().use {
                        addAll(it.readText().trim().split("\n\n"))
                    }
                }
            }
            AboutItem.Feedback -> error("Feedback uses an email dialog")
        }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = close) { Icon(Icons.Outlined.Close, "关闭") }
        }
        LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
