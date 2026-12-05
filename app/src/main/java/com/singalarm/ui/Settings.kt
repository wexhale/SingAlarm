package com.singalarm.ui

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.*
import androidx.lifecycle.*
import com.singalarm.data.*
import com.singalarm.system.SingingSettings
import com.singalarm.system.RING_CHANNEL_ID
import com.singalarm.system.ensureRingChannel
import com.singalarm.ui.brand.BrandLaunch
import com.singalarm.ui.brand.brandAnimationEnabled
import com.singalarm.ui.brand.LaunchStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.selection.selectable

internal const val BRAND_LAUNCH_ANIMATION_KEY = "brandLaunchAnimation"

internal object SettingsRanges {
    val durationSeconds = 5..60
    val percent = 0..100
}

@Composable
internal fun Settings(recognition:Boolean,alarms:List<Alarm>, tracks:List<Track>,defaultUri:String,open:(String)->Unit,vibrate:(Boolean)->Unit){
    val ctx=LocalContext.current
    val prefs=Prefs.shared(ctx)
    val snapshot = SingingSettings.read(prefs::getInt)
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    val theme = LocalAppTheme.current
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    @Composable fun divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable fun level(label:String,key:String,default:Int,range:IntRange,suffix:String){
        var value by remember{mutableIntStateOf(prefs.getInt(key,default).coerceIn(range))}
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(if (key == SingingSettings.VOLUME && value == 0) "最低" else "$value$suffix",
                    color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
            val hint = when (key) {
                SingingSettings.VOLUME -> if (value == 0) "声音略高于当前铃声即可。" else "档位越高，你的声音需要越响。"
                SingingSettings.PITCH -> when (value) {
                    0 -> "只看音量。说话、拍手都可以累计达标时长。"
                    in 1..59 -> "每句唱准部分音即可，可以整句高或低一个八度。"
                    60 -> "跟上旋律即可，整句高或低一个八度都可以。"
                    100 -> "按原曲实际音高唱，允许轻微偏差。"
                    else -> "难度越高，每句需要唱在原曲实际八度上的音越多。"
                }
                else -> null
            }
            if (hint != null) Text(hint, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            Slider(value = value.toFloat(), onValueChange = {
                val next = it.roundToInt()
                if (next != value) {
                    value = next
                    prefs.edit().putInt(key, next).apply()
                    Prefs.mirrorSettings(ctx)
                }
            }, valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = label },
                thumb = {
                    Box(Modifier.size(32.dp).background(colors.primary.copy(alpha = .12f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(22.dp).background(colors.onSurface, CircleShape)
                            .border(3.dp, colors.primary, CircleShape))
                    }
                },
                track = {
                    val fraction = (value - range.first).toFloat() / (range.last - range.first)
                    Box(Modifier.fillMaxWidth().height(5.dp).background(colors.outline, CircleShape)) {
                        Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.primary, CircleShape))
                    }
                })
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                listOf(range.first,range.last).forEach{Text("$it$suffix",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
            }
        }
    }
    val compact = LocalConfiguration.current.screenWidthDp <= 375
    val sectionGap = if (compact) 22.dp else 26.dp
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    @Composable fun heading(title: String) {
        Text(title, color = muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    }
    @Composable fun card(content: @Composable ColumnScope.() -> Unit) {
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape), content = content)
    }
    if (recognition) {
        card { level("默认跟唱时长", "duration", 10, SettingsRanges.durationSeconds, " 秒") }
        Spacer(Modifier.height(sectionGap))
        heading("识别要求")
        Spacer(Modifier.height(10.dp))
        card {
            level("音量", SingingSettings.VOLUME, snapshot.volume, SettingsRanges.percent, "%")
            divider()
            level("音调", SingingSettings.PITCH, snapshot.pitch, SettingsRanges.percent, "%")
        }
        return
    }
    @Composable fun item(label: String, icon: ImageVector?, interaction: Modifier,
                         trailing: @Composable () -> Unit) {
        Row(Modifier.fillMaxWidth().then(interaction).heightIn(min = 60.dp)
            .padding(horizontal = if (compact) 13.dp else 15.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(label, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            trailing()
        }
    }
    @Composable fun link(label: String, icon: ImageVector, value: String = "",
                         badge: Color? = null, click: () -> Unit) {
        item(label, icon, Modifier.clickable(onClick = click)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (value.isNotEmpty()) Text(value, Modifier.widthIn(max = 112.dp).then(
                    if (badge == null) Modifier else Modifier.background(badge.copy(alpha = .12f), RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp)), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = badge ?: muted, fontSize = if (badge == null) 13.5.sp else 11.5.sp)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    heading("跟唱识别")
    Spacer(Modifier.height(10.dp))
    RecognitionCard(prefs.getInt("duration", 10), snapshot) {
        open("识别参数")
    }
    Spacer(Modifier.height(sectionGap))
    heading("声音")
    Spacer(Modifier.height(10.dp))
    card {
    link("默认铃声", Icons.Outlined.MusicNote, ringtoneDisplayName(defaultUri,tracks)){open("默认铃声")}
    divider()
    Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) { SystemAlarmVolume() }
    divider()
    val allOn=alarms.isNotEmpty() && alarms.all{it.vibration}
    val vibration = if(alarms.isEmpty()) prefs.getBoolean("vibration",true) else allOn
    item("所有闹钟振动", null, Modifier.toggleable(vibration, enabled = alarms.isNotEmpty(),
        role = Role.Switch, onValueChange = { confirm = it })) {
        Switch(vibration, null, enabled = alarms.isNotEmpty())
    }
    divider()
    link("铃声库", Icons.Outlined.LibraryMusic) { open("铃声库") }
    }
    Spacer(Modifier.height(sectionGap))
    heading("体验与系统")
    Spacer(Modifier.height(10.dp))
    card {
        var animationEnabled by remember(prefs) {
            mutableStateOf(brandAnimationEnabled(prefs))
        }
        item("开屏动画", Icons.Outlined.Animation,
            Modifier.toggleable(value = animationEnabled, role = Role.Switch) { enabled ->
                prefs.edit().putBoolean(BRAND_LAUNCH_ANIMATION_KEY, enabled).apply()
                animationEnabled = enabled
            }) {
            Switch(checked = animationEnabled, onCheckedChange = null)
        }
        if (animationEnabled) {
            var selected by remember(prefs) { mutableStateOf(LaunchStyle.saved(prefs)) }
            var picking by rememberSaveable { mutableStateOf(false) }
            var preview by remember { mutableStateOf<LaunchStyle?>(null) }
            divider()
            link("动画样式", Icons.Outlined.Animation, selected.label) { picking = true }
            if (picking && preview == null) {
                AlertDialog(onDismissRequest = { picking = false }, title = { Text("动画样式") },
                    text = {
                        Column {
                            LaunchStyle.entries.forEach { style ->
                                Row(Modifier.fillMaxWidth().selectable(selected == style, role = Role.RadioButton) {
                                    selected = style
                                    prefs.edit().putString(LaunchStyle.preference, style.name).apply()
                                }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected == style, onClick = null)
                                    Spacer(Modifier.width(12.dp))
                                    Text(style.label)
                                }
                            }
                        }
                    }, dismissButton = { TextButton(onClick = { preview = selected }) { Text("预览") } },
                    confirmButton = { TextButton(onClick = { picking = false }) { Text("完成") } })
            }
            preview?.let { style ->
                Dialog(onDismissRequest = { preview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    BrandLaunch(true, true, style, { preview = null }) {}
                }
            }
        }
    divider()
    link("设置预览", Icons.Outlined.GpsFixed){open("预览")}
    divider()
    val pending = permissionStatuses().values.count { !it.ready }
    link("权限管理", Icons.Outlined.Shield,
        if (pending == 0) "全部正常" else "${pending} 项待处理", if (pending == 0) accent else Color(theme.pending)){open("权限管理")}
    divider()
    val version = remember(ctx) { ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName.orEmpty() }
    link("检查更新", Icons.Outlined.Refresh, version) {
        android.widget.Toast.makeText(ctx, "尚未配置更新来源", android.widget.Toast.LENGTH_SHORT).show()
    }
    divider()
    link("关于 SingAlarm", Icons.Outlined.Info){open("关于")}
    divider()
    link("主题配色", Icons.Outlined.Palette, theme.label) { choosingTheme = true }
    }
    if (choosingTheme) {
        AlertDialog(onDismissRequest = { choosingTheme = false }, title = { Text("主题配色") },
            confirmButton = {}, text = {
                Column(Modifier.selectableGroup()) {
                    AppTheme.values().forEach { option ->
                        val selected = option == theme
                        Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                            Prefs.dpSettings(ctx).edit().putString(AppTheme.KEY, option.id).apply()
                            choosingTheme = false
                        }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected, onClick = null)
                            Text(option.label, Modifier.padding(start = 12.dp))
                        }
                    }
                }
            })
    }
    Spacer(Modifier.height(22.dp))
    confirm?.let { enabling ->
        SingAlarmDialog(
            if(enabling) "开启所有闹钟铃声震动？" else "关闭所有闹钟铃声震动？",
            listOf(
                DialogAction(if(enabling) "确认开启" else "确认关闭") { confirm=null; vibrate(enabling) },
                DialogAction("取消") { confirm=null }
            )
        ) { confirm=null }
    }
}

@Composable
private fun RecognitionCard(duration: Int, settings: SingingSettings, open: () -> Unit) {
    val theme = LocalAppTheme.current
    val accent = MaterialTheme.colorScheme.primary
    val foreground = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(theme.gradientStart), Color(theme.gradientMiddle), Color(theme.gradientEnd))))
            .drawBehind {
                val center = Offset(size.width * .86f, size.height * .83f)
                drawCircle(Color(theme.gradientStart).copy(alpha = 22 / 255f), 147.dp.toPx(), center, style = Stroke(29.dp.toPx()))
                drawCircle(Color(theme.gradientStart).copy(alpha = 66 / 255f), 118.dp.toPx(), center, style = Stroke(28.dp.toPx()))
                drawCircle(Color(theme.accent).copy(alpha = 117 / 255f), 104.dp.toPx(), center, style = Stroke(1.dp.toPx()))
            }
            .border(1.dp, Color(theme.border), shape).clickable(role = Role.Button, onClick = open)
            .padding(start = 16.dp, end = 16.dp, top = 17.dp, bottom = 15.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val iconShape = RoundedCornerShape(15.dp)
            Box(Modifier.size(46.dp).background(Color(theme.gradientStart), iconShape)
                .border(1.dp, Color(theme.border), iconShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Mic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("跟唱识别", Modifier.weight(1f), color = foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val statsShape = RoundedCornerShape(15.dp)
        Row(Modifier.fillMaxWidth().background(Color(theme.background).copy(alpha = 220 / 255f), statsShape)
            .border(1.dp, Color(theme.border), statsShape).padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun metric(label: String, value: String, unit: String) {
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(value.toString(), Modifier.alignByBaseline(), color = accent,
                            fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(unit, Modifier.alignByBaseline(), color = foreground, fontSize = 13.sp)
                    }
                }
            }
            metric("跟唱时长", duration.toString(), "秒")
            Spacer(Modifier.width(1.dp).height(30.dp).background(Color(theme.border)))
            metric("音量", if (settings.volume == 0) "最低" else "${settings.volume}%", "")
            metric("音调", settings.pitch.toString(), "%")
        }
    }
}

private data class PermissionStatus(val ready: Boolean, val label: String = if (ready) "已允许" else "未允许")
private val Map<String,PermissionStatus>.pendingLabel get() = "${values.count { !it.ready }} 项未开启"

private val audioPermissionName get() = if (Build.VERSION.SDK_INT >= 33) "音乐和音频" else "存储"

private val audioReadPermission get() =
    if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
private fun permissionStatuses(refresh: Int = 0): Map<String,PermissionStatus> {
    val ctx = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return remember(ctx,resumed,refresh) {
        val access = com.singalarm.system.AlarmAccess.read(ctx)
        val notifications = ctx.getSystemService(NotificationManager::class.java)
        val importance = notifications.ensureRingChannel().importance
        buildMap {
            put("允许通知", PermissionStatus(notifications.areNotificationsEnabled()))
            put("闹钟响铃", PermissionStatus(importance != NotificationManager.IMPORTANCE_NONE, when (importance) {
                NotificationManager.IMPORTANCE_NONE -> "已关闭"
                NotificationManager.IMPORTANCE_MIN -> "最低"
                NotificationManager.IMPORTANCE_LOW -> "低"
                NotificationManager.IMPORTANCE_DEFAULT -> "默认"
                NotificationManager.IMPORTANCE_HIGH -> "高"
                NotificationManager.IMPORTANCE_MAX -> "最高"
                else -> "查看设置"
            }))
            if(Build.VERSION.SDK_INT>=34) put("允许全屏通知", PermissionStatus(access.fullScreenIntent))
            put("闹钟和提醒", PermissionStatus(access.exact))
            put("麦克风", PermissionStatus(access.microphone))
            put("忽略电池优化", PermissionStatus(ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)))
            put(audioPermissionName, PermissionStatus(ctx.checkSelfPermission(audioReadPermission)==PackageManager.PERMISSION_GRANTED))
        }
    }
}

@Composable
internal fun Permissions(management: Boolean = false){
    val ctx=LocalContext.current
    var revision by remember {mutableIntStateOf(0)}
    val activity = ctx as com.singalarm.MainActivity
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){revision++}
    val statuses = permissionStatuses(revision)
    val uri=Uri.parse("package:${ctx.packageName}")
    fun details(){activity.openPermissionSettings(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))}
    fun request(permission: String) {
        val prefs = Prefs.shared(ctx)
        val asked = "requested:$permission"
        if (prefs.getBoolean(asked,false) && !activity.shouldShowRequestPermissionRationale(permission)) {
            details()
        } else {
            prefs.edit().putBoolean(asked,true).apply()
            ask.launch(permission)
        }
    }
    fun systemPage(intent: Intent) {
        runCatching { activity.openPermissionSettings(intent) }.onFailure { details() }
    }
    val shape = RoundedCornerShape(18.dp)
    val panel = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline, shape)
    if (management) {
        Column(panel.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(statuses.pendingLabel, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                statuses.values.forEach { status ->
                    Spacer(Modifier.weight(1f).height(4.dp).background(permissionTint(status), RoundedCornerShape(50)))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    } else Text(statuses.pendingLabel,Modifier.padding(12.dp))
    val purposes = mapOf("麦克风" to "跟唱解锁时录音", "允许通知" to "应用通知总开关",
        "闹钟响铃" to "荣耀手机要让响铃页覆盖锁屏，必须开启「横幅通知」。点此进入「提醒方式」，同时开启「锁屏通知」，并关闭「静默通知」。",
        "闹钟和提醒" to "允许设置精确闹钟，按设定时间响铃", "允许全屏通知" to "允许闹钟到点时自动打开锁屏响铃页",
        "忽略电池优化" to "允许应用在后台运行时忽略电池优化", audioPermissionName to "从设备音乐库导入铃声")
    Column(if (management) panel else Modifier) {
    statuses.entries.forEachIndexed { index, (name, status) ->
        val granted = status.ready
        val activate: () -> Unit = {
            when(name) {
                "麦克风" -> if(granted) details() else request(Manifest.permission.RECORD_AUDIO)
                audioPermissionName -> if(granted) details() else request(audioReadPermission)
                "允许通知" -> if(Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    request(Manifest.permission.POST_NOTIFICATIONS)
                else systemPage(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE,ctx.packageName))
                "闹钟响铃" -> systemPage(Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE,ctx.packageName)
                    .putExtra(AndroidSettings.EXTRA_CHANNEL_ID,RING_CHANNEL_ID))
                "闹钟和提醒" -> systemPage(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri))
                "允许全屏通知" -> if(Build.VERSION.SDK_INT>=34) systemPage(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,uri)) else details()
                "忽略电池优化" -> systemPage(if(granted) Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    else Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,uri))
            }
        }
        if (management) {
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            PermissionItem(name, purposes.getValue(name), status.label, permissionTint(status), activate)
        } else Choice(name+"\n"+purposes.getValue(name), status.label, activate)
    }
    if (Build.MANUFACTURER.equals("HONOR", ignoreCase = true) || Build.BRAND.equals("HONOR", ignoreCase = true)) {
        if (management) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        var showManualPath by rememberSaveable { mutableStateOf(false) }
        val openStartupSettings = {
            val intent = Intent("hihonor.intent.action.HSM_STARTUPAPP_MANAGER")
                .setPackage("com.hihonor.systemmanager")
            try {
                activity.openPermissionSettings(intent)
                showManualPath = false
            } catch (_: ActivityNotFoundException) {
                showManualPath = true
            } catch (_: SecurityException) {
                showManualPath = true
            }
        }
        val name = "应用启动管理（荣耀）"
        val manualPath = "请在手机设置中搜索「应用启动管理」。"
        val guidance = "找到「跟唱闹钟」，改为手动管理，开启「允许自启动」和「允许后台活动」。在最近任务中锁定闹钟卡片，避免一键清理中断响铃。"
        if (management) {
            val description = if (showManualPath) "$manualPath\n$guidance" else guidance
            PermissionItem(name, description, "去设置", MaterialTheme.colorScheme.primary, openStartupSettings)
        } else {
            Choice(name, "去设置", openStartupSettings)
            if (showManualPath) Text(manualPath, Modifier.padding(horizontal = 12.dp))
            Text(guidance, Modifier.padding(12.dp))
        }
    }
    }
    if (management) Spacer(Modifier.height(14.dp))
    Column(if (management) panel else Modifier) {
        Choice("应用权限设置"){details()}
    }
}

@Composable
private fun permissionTint(status: PermissionStatus) =
    if (status.ready) MaterialTheme.colorScheme.primary else Color(LocalAppTheme.current.pending)

@Composable
private fun PermissionItem(name: String, purpose: String, badge: String, tint: Color, activate: () -> Unit) {
    val icon = when (name) {
        "允许通知", "闹钟响铃" -> Icons.Outlined.Notifications
        "闹钟和提醒" -> Icons.Outlined.Alarm
        "麦克风" -> Icons.Outlined.Mic
        "忽略电池优化" -> Icons.Outlined.BatteryChargingFull
        "允许全屏通知" -> Icons.Outlined.Fullscreen
        "应用启动管理（荣耀）" -> Icons.Outlined.Settings
        else -> Icons.Outlined.LibraryMusic
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = activate).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = muted)
            Text(name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.background(tint.copy(alpha = .08f), RoundedCornerShape(50))
                .border(1.dp, tint.copy(alpha = .24f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Spacer(Modifier.size(5.dp).background(tint, RoundedCornerShape(50)))
                Text(badge, color = tint, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(purpose, color = muted, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun SystemAlarmVolume() {
    val ctx = LocalContext.current
    val manager = remember(ctx) { ctx.getSystemService(android.media.AudioManager::class.java) }
    val stream = android.media.AudioManager.STREAM_ALARM
    var current by remember { mutableIntStateOf(manager.getStreamVolume(stream)) }
    val minimum = manager.getStreamMinVolume(stream)
    val maximum = manager.getStreamMaxVolume(stream)
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) current = manager.getStreamVolume(stream)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val fixed = manager.isVolumeFixed || minimum == maximum
    Row(Modifier.fillMaxWidth()) {
        Text("闹钟音量", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val percent = if (maximum > minimum) ((current - minimum) * 100f / (maximum - minimum)).roundToInt() else 100
        Text(if (fixed) "系统固定 · $percent%" else "$percent%", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
    }
    if (fixed) {
        Slider(value = current.toFloat(), onValueChange = {}, enabled = false,
            valueRange = minimum.toFloat()..maximum.toFloat())
        return
    }
    PrototypeSlider(current.toFloat(), { value ->
        val requested = value.roundToInt().coerceIn(minimum, maximum)
        val result = writeAlarmVolume(requested, { manager.setStreamVolume(stream, it, 0) }, { manager.getStreamVolume(stream) })
        current = result.first
        if(!result.second)
            android.widget.Toast.makeText(ctx,"系统未允许此音量",android.widget.Toast.LENGTH_SHORT).show()
    }, minimum.toFloat()..maximum.toFloat())
}

internal fun writeAlarmVolume(requested: Int, write: (Int) -> Unit, read: () -> Int): Pair<Int, Boolean> {
    val accepted = try {
        write(requested)
        true
    } catch (_: SecurityException) {
        false
    }
    val actual = read()
    return actual to (accepted && actual == requested)
}
