package com.singalarm.ui

import android.media.RingtoneManager
import android.widget.Toast
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.singalarm.data.*
import com.singalarm.system.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.sin

internal fun Alarm.timeText() = "%02d:%02d".format(hour, minute)
internal fun Alarm.ruleText() = when (repeat) {
    "每隔N天" -> "每隔 ${interval} 天"
    "自定义" -> "周" + "一二三四五六日".filterIndexed { i, _ -> weekdays and (1 shl i) != 0 }
    else -> repeat
}

@Composable
internal fun Choice(name: String, value: String = "", click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 54.dp).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f)); Text(value, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun List<String>.permissionLabels() = joinToString("、") {
    when (it) {
        "精确闹钟" -> "闹钟和提醒"
        "全屏响铃" -> "允许全屏通知"
        "通知" -> "允许通知"
        else -> it
    }
}

@Composable
fun AlarmApp(foregroundEntry: Int) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    val dao = remember { Store.get(ctx).dao() }
    val repository = remember(ctx) { AlarmRepository(ctx) }
    val saveAlarm = remember(repository) { SaveAlarmUseCase(repository) }
    val activeSession by RingSessionBus.activeSession.collectAsState()
    val prefs = remember { Prefs.shared(ctx) }
    val alarms by dao.observeAlarms().collectAsState(emptyList())
    val tracks by dao.tracks().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(if (prefs.getBoolean("permissionGuideShown", false)) "闹钟" else "首次授权") }
    var draft by rememberSaveable { mutableStateOf(Alarm()) }
    var repeatDraft by rememberSaveable { mutableStateOf(Alarm()) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(Alarm()) }
    var saving by remember { mutableStateOf(false) }
    var defaultUri by remember { mutableStateOf(prefs.getString("ringUri", "") ?: "") }
    val systemDuration by androidx.compose.runtime.produceState(0L) {
        value = withContext(Dispatchers.IO) {
            audioDuration(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
        }
    }
    LaunchedEffect(tracks) {
        tracks.filter { it.status == "未分析" && it.durationMs <= 0 }.forEach { track ->
            val (artist, duration) = withContext(Dispatchers.IO) {
                readAudioMetadata(ctx, android.net.Uri.parse(track.uri))
            }
            if (duration > 0 || artist.isNotBlank()) Store.get(ctx).withTransaction {
                if (dao.tracks().first().none { it == track }) return@withTransaction
                dao.putTrack(track.copy(
                    artist = track.artist.ifBlank { artist },
                    durationMs = if (duration > 0) duration else track.durationMs
                ))
            }
        }
    }
    LaunchedEffect(Unit) {
        if (!prefs.getBoolean("practiceInstalled",false)) {
            val practice=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){PracticeTrack.create(ctx)}
            dao.addTrack(practice)
            val settings=prefs.edit().putBoolean("practiceInstalled",true)
            if(!prefs.contains("ringUri")) {defaultUri=practice.uri;settings.putString("ringUri",practice.uri)}
            settings.apply()
        }
    }
    LaunchedEffect(tracks){tracks.filter{it.status=="分析中" || it.status=="等待分析"}.forEach{AnalysisJobs.start(ctx.applicationContext,dao,it)}}
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    var candidate by rememberSaveable { mutableStateOf<Alarm?>(null) }
    var origin by rememberSaveable { mutableStateOf("") }
    var exitAfterSave by rememberSaveable { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    LaunchedEffect(foregroundEntry) {
        if (page == "首次授权") prefs.edit().putBoolean("permissionGuideShown",true).apply()
        else if (foregroundEntry > 0) {
            val needsMic = dao.alarms().any { it.singing && (it.enabled || it.pendingPermission) }
            val access = AlarmAccess.read(ctx)
            val absent = (access.missing(needsMic) + access.recommendedMissing()).distinct()
            if (absent.isNotEmpty()) {
                hint = "待授权：" + absent.permissionLabels()
                kotlinx.coroutines.delay(1000)
                hint = ""
            }
        }
    }
    fun save(a: Alarm, exit: Boolean = false) {
        if (saving) return
        if (a.enabled && AlarmAccess.read(ctx).missing(a.singing).isNotEmpty()) {
            candidate = a
            origin = page
            exitAfterSave = exit
            return
        }
        saving = true
        scope.launch {
            try {
                if (!saveAlarm(if(a.enabled) a.copy(pendingPermission=false) else a)) toast("预约失败，已保存为待授权闹钟")
                if (exit) page = "闹钟"
            } finally { saving = false }
        }
    }
    fun back() {
        if(page == "权限管理" && candidate != null) {
            page = origin
            val alarm = requireNotNull(candidate)
            if(AlarmAccess.read(ctx).missing(alarm.singing).isEmpty()) {
                candidate = null
                save(alarm, exitAfterSave)
            }
            return
        }
        page = when(page) {
        "首次授权" -> "闹钟"
        "识别参数" -> "设置"
        "新增闹钟", "编辑闹钟", "设置" -> "闹钟"
        "默认铃声", "铃声库", "预览", "权限管理", "关于" -> "设置"
        "响铃日历" -> "重复"
        else -> if (draft.id == 0L) "新增闹钟" else "编辑闹钟"
    } }
    BackHandler(page != "闹钟") { back() }
    val root = page == "闹钟" || page == "设置"
    val editorPage = page == "新增闹钟" || page == "编辑闹钟"
    val side = if (page == "设置") 20.dp else if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 375) 16.dp else 24.dp
    val background = when (page) {
        "设置", "权限管理" -> MaterialTheme.colorScheme.background
        else -> ProtoBackground
    }
    Column(Modifier.fillMaxSize().background(background).systemBarsPadding()) {
        if(hint.isNotEmpty()) Text(hint,Modifier.padding(horizontal=side))
        AppHeader(page, side, onBack={back()}, onAdd={
            draft = Alarm(ringUri=defaultUri, singing=tracks.any{it.uri==defaultUri && it.status=="就绪"},
                vibration=prefs.getBoolean("vibration",true), targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds))
            page="新增闹钟"
        }, onSave={
            if(page=="重复"){ draft=repeatDraft;back() }
            else if(draft.soundType == AlarmSoundType.SILENT && draft.singing)
                toast("静音铃声无法用于跟唱，请关闭跟唱或更换铃声")
            else if(draft.singing && tracks.none { it.uri==draft.ringUri && it.status=="就绪" })
                toast("请选择已完成旋律分析的歌曲")
            else save(draft.copy(skipAt=0),true)
        },saveEnabled=page!="重复" || repeatDraft.repeat!="自定义" || repeatDraft.weekdays!=0,
            action={if(page=="铃声库") LibraryImportButton(dao, tracks)})
        val isRingtone = page=="闹钟铃声" || page=="默认铃声"
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val viewportHeight=maxHeight
            key(page) { Column(Modifier.fillMaxSize()
                .then(if(page=="铃声库") Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientMiddle),Color(theme.gradientEnd)))) else Modifier)
                .then(if(isRingtone) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientEnd)))) else Modifier)
                .then(if(page=="铃声库") Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal=if(root || editorPage) side else if(page=="预览") 0.dp else if(page=="权限管理") 15.dp else 24.dp)
                .padding(top=if(root || editorPage || page=="预览") 0.dp else 20.dp)) {
                when(page) {
                    "闹钟" -> {
                        if (activeSession != null) Choice("返回活动响铃") { RingActivity.openActive(ctx) }
                        HomePage(alarms, tracks, edit={draft=it.normalizeForRinging();page="编辑闹钟"},
                        toggle={ if(it.enabled){selected=it;dialog="开关"} else save(it.copy(enabled=true,skipAt=0)) },
                        delete={a->scope.launch {repository.deleteAlarm(a.id)}})
                    }
                    "新增闹钟","编辑闹钟" -> Editor(draft,{ draft=it },{if(it=="重复") repeatDraft=draft;page=it}, tracks,{dialog="删除"})
                    "重复" -> RepeatPage(repeatDraft){repeatDraft=it}
                    "闹钟铃声","默认铃声" -> {
                        val edit=page=="闹钟铃声"
                        var silentConfirm by remember { mutableStateOf(false) }
                        var analyzeAsk by remember { mutableStateOf<Track?>(null) }
                        var restoreSinging by remember { mutableStateOf(false) }
                        fun choose(track:Track) {
                            if(!edit) {
                                defaultUri=track.uri;prefs.edit().putString("ringUri",track.uri).apply()
                                return
                            }
                            if(track.uri==SILENT_RING_URI) {
                                if(draft.singing) silentConfirm=true
                                else draft=draft.copy(ringUri=track.uri).normalizeForRinging()
                                return
                            }
                            var singing=draft.singing || restoreSinging
                            if(track.uri.isNotBlank() && singing && track.status!="就绪") {
                                analyzeAsk=track; return
                            }
                            if(track.uri.isBlank()) singing=false
                            draft=draft.copy(ringUri=track.uri, singing=singing).normalizeForRinging()
                            restoreSinging=false
                        }
                        if(edit) { RingtoneVibration(draft.vibration){draft=draft.copy(vibration=it)};Spacer(Modifier.height(16.dp)) }
                        val selectedUri = if (edit) draft.ringUri else defaultUri
                        val row: @Composable (Track) -> Unit = { track ->
                            RingtoneRow(track, track.uri == selectedUri) { choose(track) }
                            Spacer(Modifier.height(14.dp))
                        }
                        row(Track("", SYSTEM_DEFAULT_RING_LABEL, "", durationMs = systemDuration))
                        row(Track(SILENT_RING_URI, SILENT_RING_LABEL, ""))
                        RingtoneGroups(tracks, row)
                        if(silentConfirm) SingAlarmDialog(
                            "开启静音后无法使用跟唱模式闹钟，确认开启？",
                            listOf(
                                DialogAction("确认开启") {
                                    silentConfirm=false
                                    restoreSinging=draft.singing
                                    draft=draft.copy(ringUri=SILENT_RING_URI,singing=false).normalizeForRinging()
                                },
                                DialogAction("取消") { silentConfirm=false }
                            )
                        ) { silentConfirm=false }
                        analyzeAsk?.let { track ->
                            SingAlarmDialog(
                                "该歌曲尚未分析，跟唱闹钟需要先分析旋律",
                                listOf(
                                    DialogAction("去分析") {
                                        analyzeAsk=null
                                        draft=draft.copy(ringUri=track.uri,singing=true)
                                        restoreSinging=false
                                        AnalysisJobs.start(ctx.applicationContext,dao,track)
                                    },
                                    DialogAction("取消") { analyzeAsk=null }
                                )
                            ) { analyzeAsk=null }
                        }
                    }
                    "铃声库" -> Library(dao,tracks,defaultUri){ uri ->
                        defaultUri=uri;prefs.edit().putString("ringUri",uri).apply()
                    }
                    "设置","识别参数" -> Settings(page=="识别参数",alarms,tracks,defaultUri,{page=it},{ enabled ->
                        scope.launch { repository.updateAllVibration(enabled);prefs.edit().putBoolean("vibration",enabled).apply() }
                    })
                    "预览" -> PreviewCards(viewportHeight,ringtoneDisplayName(defaultUri, tracks),defaultUri){ singing ->
                        RingActivity.preview(ctx,Alarm(ringUri=defaultUri,singing=singing,targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds)),settingsBars=true)
                    }
                    "首次授权" -> {
                        Text("请开启「允许通知」和「闹钟和提醒」。要在锁屏上显示响铃页，请检查下方的「闹钟响铃」设置。跟唱解锁还需允许使用麦克风。")
                        Permissions()
                        TextButton({back()}){Text("返回闹钟")}
                    }
                    "权限管理" -> Permissions(management = true)
                    "关于" -> Text("SingAlarm · 跟唱闹钟\n版本 ${ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName}")
                }
                if(page!="铃声库") Spacer(Modifier.height(16.dp))
            } }
        }
        if(page=="识别参数") Button(onClick={
            val track = tracks.firstOrNull { it.uri==defaultUri && it.status=="就绪" }
                ?: tracks.firstOrNull { it.status=="就绪" }
            if(track == null) toast("请先在铃声库完成一首歌曲的旋律分析")
            else RingActivity.preview(ctx,Alarm(ringUri=track.uri,singing=true,targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds)))
        },modifier=Modifier.fillMaxWidth().padding(horizontal=side,vertical=8.dp)){Text("测试识别效果")}
        if(root) AppNav(page,side){page=it}
    }
    candidate?.takeIf { page != "权限管理" }?.let { alarm ->
        SingAlarmDialog("启用闹钟需要" + AlarmAccess.read(ctx).missing(alarm.singing).permissionLabels(),
            listOf(DialogAction("去授权"){page="权限管理"},
                DialogAction("保存但暂不启用"){
                    candidate=null
                    save(alarm.copy(enabled=false,pendingPermission=true),exitAfterSave)
                },
                DialogAction("取消"){candidate=null})
        ){candidate=null}
    }
    if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},title={ Text(if(dialog=="删除") "删除闹钟？" else selected.timeText()+" 闹钟") },
        text={ if(dialog=="删除") Text("删除后无法撤销。") else Column {
            Choice("完全关闭"){ save(selected.copy(enabled=false,skipAt=0));dialog="" }
            Choice(if(selected.skipAt>System.currentTimeMillis()) "恢复下次响铃" else "仅关闭下一次"){
                val skip=if(selected.skipAt>System.currentTimeMillis()) 0 else selected.nextOccurrence(System.currentTimeMillis())?:0
                save(selected.copy(skipAt=skip,enabled=selected.repeat!="仅一次" || skip==0L));dialog=""
            }
        } },confirmButton={ if(dialog=="删除") TextButton({scope.launch{repository.deleteAlarm(draft.id);page="闹钟"};dialog=""}){Text("删除")} },
        dismissButton={TextButton({dialog=""}){Text("取消")}})
}


@Composable
internal fun Toggle(label:String, value:Boolean, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f)); Switch(value,change)
    }
}

@Composable
internal fun Spectrum(modifier:Modifier) {
    val theme = LocalAppTheme.current
    Canvas(modifier) {
        for(i in 0..19) {
            val x=(i+0.5f)*size.width/20
            val h=(0.12f+0.75f*kotlin.math.abs(sin(i*1.9f))*sin((i+1)*Math.PI.toFloat()/21))*size.height/2
            drawLine(Color(theme.accent),Offset(x,size.height/2-h),Offset(x,size.height/2+h),size.width/36)
        }
    }
}
