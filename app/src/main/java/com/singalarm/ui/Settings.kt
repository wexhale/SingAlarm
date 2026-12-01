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
import androidx.compose.foundation.clickable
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

internal object SettingsRanges {
    val durationSeconds = 5..60
    val pitchPercent = 1..30
    val percent = 0..100
}

@Composable
internal fun Settings(alarms:List<Alarm>, tracks:List<Track>,defaultUri:String,open:(String)->Unit,vibrate:(Boolean)->Unit){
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
        var visible by rememberSaveable { mutableStateOf(false) }
        row(label,"$value$suffix"){visible=!visible}
        if(visible) Column(Modifier.padding(start=16.dp,end=16.dp,bottom=12.dp)){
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
    group {
    Text("端侧跟唱自动解锁：原型实现（T-001 V4 标定前）", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
    level("默认跟唱时长","duration",10,SettingsRanges.durationSeconds," 秒",true);divider()
    level("音高容差","pitch",10,SettingsRanges.pitchPercent,"%",true);divider()
    level("最低音量","minimum",20,SettingsRanges.percent,"%",true);divider()
    Row(Modifier.fillMaxWidth().clickable{open("默认铃声")}.heightIn(min=56.dp).padding(horizontal=16.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically){
        Text("默认铃声",maxLines=1,softWrap=false)
        Spacer(Modifier.width(16.dp))
        Text(ringtoneDisplayName(defaultUri, tracks),Modifier.weight(1f),color=Color(0xffaab5ae),textAlign=TextAlign.End)
    };divider()
    row("铃声库","›"){open("铃声库")}
    }
    group("声音与反馈"){
    level("人声灵敏度 · 待 T-001 标定（当前预留）","sensitivity",60,SettingsRanges.percent,"%")
    level("旋律匹配 · 待 T-001 标定（当前预留）","match",75,SettingsRanges.percent,"%")
    level("闹钟音量","volume",80,SettingsRanges.percent,"%")
    val allOn=alarms.isNotEmpty() && alarms.all{it.vibration}
    row("所有闹钟震动",if(allOn)"开启" else "关闭",alarms.isNotEmpty()){confirm=!allOn}
    }
    group("体验与系统"){
    Choice("预览","进入"){open("预览")}
    Choice("检查更新"){expanded="update"}
    if(expanded=="update")Text("当前安装版本 ${ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName}，尚未配置更新来源。")
    Choice("权限管理"){open("权限管理")};Choice("关于","SingAlarm"){open("关于")}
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
internal fun Permissions(){
    val ctx=LocalContext.current
    var revision by remember {mutableIntStateOf(0)}
    val lifecycle=(ctx as androidx.activity.ComponentActivity).lifecycle
    DisposableEffect(lifecycle){
        val obs=LifecycleEventObserver{_,e->if(e==Lifecycle.Event.ON_RESUME)revision++}
        lifecycle.addObserver(obs);onDispose{lifecycle.removeObserver(obs)}
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){revision++}
    val alarm=ctx.getSystemService(AlarmManager::class.java)
    val notifications=ctx.getSystemService(NotificationManager::class.java)
    val uri=Uri.parse("package:${ctx.packageName}")
    fun details(){ctx.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))}
    key(revision){
        val mic=ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
        Choice("麦克风",if(mic)"已允许" else "未允许"){if(!mic)ask.launch(Manifest.permission.RECORD_AUDIO) else details()}
        Choice("通知",if(notifications.areNotificationsEnabled())"已允许" else "未允许"){
            if(Build.VERSION.SDK_INT>=33 && !notifications.areNotificationsEnabled())ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE,ctx.packageName))
        }
        Choice("精确闹钟",if(alarm.canScheduleExactAlarms())"已允许" else "未允许"){runCatching{ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri))}.onFailure{details()}}
        if(Build.VERSION.SDK_INT>=34)Choice("全屏响铃",if(notifications.canUseFullScreenIntent())"已允许" else "未允许"){
            runCatching{ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,uri))}.onFailure{details()}
        }
        val unrestricted=ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        Choice("忽略电池优化",if(unrestricted)"已允许" else "未允许"){
            val intent=if(unrestricted) Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                else Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,uri)
            runCatching{ctx.startActivity(intent)}.onFailure{details()}
        }
        Choice("应用权限设置"){details()}
    }
}
