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
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
import com.singalarm.system.RING_CHANNEL_ID
import com.singalarm.system.ensureRingChannel

internal const val BRAND_LAUNCH_ANIMATION_KEY = "brandLaunchAnimation"

internal object SettingsRanges {
    val durationSeconds = 5..60
    val pitchPercent = 1..30
    val percent = 0..100
}

@Composable
internal fun Settings(recognition:Boolean,alarms:List<Alarm>, tracks:List<Track>,defaultUri:String,open:(String)->Unit,vibrate:(Boolean)->Unit){
    val ctx=LocalContext.current
    val prefs=Prefs.shared(ctx)
    var expanded by remember{ mutableStateOf("") }
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    @Composable fun row(label:String,value:String,enabled:Boolean=true,click:()->Unit){
        Row(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=click).heightIn(min=56.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f))
            Text(value,color=Color(0xffaab5ae))
        }
    }
    @Composable fun divider()=HorizontalDivider(color=Color(0xff303634))
    @Composable fun level(label:String,key:String,default:Int,range:IntRange,suffix:String,bounds:Boolean=false){
        var value by remember{mutableIntStateOf(prefs.getInt(key,default))}
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(label, Modifier.weight(1f))
            Text("$value$suffix")
        }
        Column(Modifier.padding(start=16.dp,end=16.dp,bottom=12.dp)){
            PrototypeSlider(value.toFloat(), {
                value = it.roundToInt()
                prefs.edit().putInt(key, value).apply()
                Prefs.mirrorSettings(ctx)
            }, range.first.toFloat()..range.last.toFloat())
            if(bounds)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                listOf(range.first,range.last).forEach{Text("$it$suffix",style=MaterialTheme.typography.bodySmall,color=Color(0xffaab5ae))}
            }
        }
    }
    @Composable fun group(title:String="",content:@Composable ColumnScope.()->Unit){
        if(title.isNotBlank()) Text(title,Modifier.padding(top=16.dp,bottom=8.dp),style=MaterialTheme.typography.titleMedium)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface),content=content)
    }
    if (recognition) {
        group("基础识别规则") {
            level("默认跟唱时长","duration",10,SettingsRanges.durationSeconds," 秒",true)
            level("音高容差","pitch",10,SettingsRanges.pitchPercent,"%",true)
        }
        group("声音识别参数") {
            level("最低音量","minimum",20,SettingsRanges.percent,"%",true)
            level("人声灵敏度 · 待标定","sensitivity",60,SettingsRanges.percent,"%")
        }
        group("旋律匹配") {
            level("匹配阈值 · 待标定","match",75,SettingsRanges.percent,"%")
        }
        return
    }
    Text("跟唱识别", Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
    RecognitionCard(prefs.getInt("duration", 10), prefs.getInt("pitch", 10)) {
        open("识别参数")
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        Text("声音",style=MaterialTheme.typography.titleMedium)
        TextButton({open("铃声库")}){Text("铃声库")}
    }
    group {
    row("默认铃声",ringtoneDisplayName(defaultUri,tracks)){open("默认铃声")}
    SystemAlarmVolume()
    val allOn=alarms.isNotEmpty() && alarms.all{it.vibration}
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
        Text("所有闹钟振动", Modifier.weight(1f))
        Switch(if(alarms.isEmpty()) prefs.getBoolean("vibration",true) else allOn,
            onCheckedChange={confirm=it}, enabled=alarms.isNotEmpty())
    }
    }
    group("体验与系统"){
        var animationEnabled by remember(prefs) {
            mutableStateOf(prefs.getBoolean(BRAND_LAUNCH_ANIMATION_KEY, true))
        }
        Row(
            Modifier.fillMaxWidth().toggleable(value = animationEnabled, role = Role.Switch) { enabled ->
                prefs.edit().putBoolean(BRAND_LAUNCH_ANIMATION_KEY, enabled).apply()
                animationEnabled = enabled
            }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("开屏动画", Modifier.weight(1f))
            Switch(checked = animationEnabled, onCheckedChange = null)
        }
    Choice("设置预览","进入"){open("预览")}
    Choice("权限管理", permissionStatuses().pendingLabel){open("权限管理")}
    Choice("检查更新"){expanded="update"}
    if(expanded=="update")Text("当前安装版本 ${ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName}，尚未配置更新来源。")
    Choice("关于 SingAlarm"){open("关于")}
    }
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
private fun RecognitionCard(duration: Int, pitch: Int, open: () -> Unit) {
    val accent = Color(0xff38ddba)
    val foreground = Color(0xffeff7f5)
    val shape = RoundedCornerShape(23.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xff142d29), Color(0xff0c1214))))
            .drawBehind {
                val center = Offset(size.width * .86f, size.height * .83f)
                drawCircle(Color(0x16193b35), 147.dp.toPx(), center, style = Stroke(29.dp.toPx()))
                drawCircle(Color(0x42193b35), 118.dp.toPx(), center, style = Stroke(28.dp.toPx()))
                drawCircle(Color(0x7529564e), 104.dp.toPx(), center, style = Stroke(1.dp.toPx()))
            }
            .border(1.dp, Color(0xff24594e), shape).clickable(role = Role.Button, onClick = open)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            val iconShape = RoundedCornerShape(15.dp)
            Box(Modifier.size(48.dp).background(Color(0xff153a32), iconShape)
                .border(1.dp, Color(0xff227661), iconShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Mic, null, tint = accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("跟唱识别", color = foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("调整演唱判定，决定多准确地唱完才能关闭闹钟", color = Color(0xffb0c3be),
                    fontSize = 14.sp, lineHeight = 21.sp)
            }
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = accent)
        }
        val statsShape = RoundedCornerShape(15.dp)
        Row(Modifier.fillMaxWidth().background(Color(0xdc091010), statsShape)
            .border(1.dp, Color(0xff173730), statsShape).padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun metric(label: String, value: Int, unit: String) {
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(label, color = Color(0xffa2b6b0), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(value.toString(), Modifier.alignByBaseline(), color = accent,
                            fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(unit, Modifier.alignByBaseline(), color = foreground, fontSize = 13.sp)
                    }
                }
            }
            metric("跟唱时长", duration, "秒")
            Spacer(Modifier.width(1.dp).height(30.dp).background(Color(0xff24453d)))
            metric("音高容差", pitch, "%")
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
internal fun Permissions(){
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
    Text(statuses.pendingLabel,Modifier.padding(12.dp))
    val purposes = mapOf("麦克风" to "跟唱解锁时录音", "允许通知" to "应用通知总开关",
        "闹钟响铃" to "荣耀手机要让响铃页覆盖锁屏，必须开启「横幅通知」。点此进入「提醒方式」，同时开启「锁屏通知」，并关闭「静默通知」。",
        "闹钟和提醒" to "允许设置精确闹钟，按设定时间响铃", "允许全屏通知" to "允许闹钟到点时自动打开锁屏响铃页",
        "忽略电池优化" to "允许应用在后台运行时忽略电池优化", audioPermissionName to "从设备音乐库导入铃声")
    statuses.forEach { (name, status) ->
        val granted = status.ready
        Choice(name+"\n"+purposes.getValue(name), status.label) {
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
    }
    if (Build.MANUFACTURER.equals("HONOR", ignoreCase = true) || Build.BRAND.equals("HONOR", ignoreCase = true)) {
        var showManualPath by rememberSaveable { mutableStateOf(false) }
        Choice("应用启动管理（荣耀）", "去设置") {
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
        if (showManualPath) Text("请在手机设置中搜索「应用启动管理」。", Modifier.padding(horizontal = 12.dp))
        Text("找到「跟唱闹钟」，改为手动管理，开启「允许自启动」和「允许后台活动」。在最近任务中锁定闹钟卡片，避免一键清理中断响铃。",
            Modifier.padding(12.dp))
    }
    Choice("应用权限设置"){details()}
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
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("系统闹钟音量", Modifier.weight(1f))
        Text(if (fixed) "系统固定 · $current / $maximum" else "$current / $maximum")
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
