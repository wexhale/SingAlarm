package com.singalarm.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
        Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp))
    }
}

@Composable
fun AlarmApp() {
    val ctx = LocalContext.current
    val dao = remember { Store.get(ctx).dao() }
    val repository = remember(ctx) { AlarmRepository(ctx) }
    val saveAlarm = remember(repository) { SaveAlarmUseCase(repository) }
    val activeSession by RingSessionBus.activeSession.collectAsState()
    val owner = LocalLifecycleOwner.current
    var missing by remember(repository) { mutableStateOf(repository.exactAlarmPermissionMissing) }
    DisposableEffect(owner, repository) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) missing = repository.exactAlarmPermissionMissing
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val prefs = remember { Prefs.shared(ctx) }
    val alarms by dao.observeAlarms().collectAsState(emptyList())
    val tracks by dao.tracks().collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf("闹钟") }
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
    fun save(a: Alarm, exit: Boolean = false) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                if (!saveAlarm(a)) toast("闹钟已保存，请在权限管理中允许精确闹钟")
                if (exit) page = "闹钟"
            } finally { saving = false }
        }
    }
    fun back() { page = when(page) {
        "新增闹钟", "编辑闹钟", "设置" -> "闹钟"
        "默认铃声", "铃声库", "预览", "权限管理", "关于" -> "设置"
        "响铃日历" -> "重复"
        else -> if (draft.id == 0L) "新增闹钟" else "编辑闹钟"
    } }
    BackHandler(page != "闹钟") { back() }
    val root = page == "闹钟" || page == "设置"
    val editorPage = page == "新增闹钟" || page == "编辑闹钟"
    val side = if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 375) 16.dp else 24.dp
    Column(Modifier.fillMaxSize().background(ProtoBackground).systemBarsPadding()) {
        AppHeader(page, side, onBack={back()}, onAdd={
            draft = Alarm(ringUri=defaultUri, singing=tracks.any{it.uri==defaultUri && it.status=="就绪"},
                vibration=prefs.getBoolean("vibration",true), targetSeconds=prefs.getInt("duration",10))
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
                .then(if(page=="铃声库") Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xff1d2829),Color(0xff171b20),Color(0xff101313)))) else Modifier)
                .then(if(isRingtone) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xff232729),Color(0xff101213)))) else Modifier)
                .then(if(page=="铃声库") Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal=if(root || editorPage) side else if(page=="预览") 0.dp else 24.dp)
                .padding(top=if(root || editorPage || page=="预览") 0.dp else 20.dp)) {
                when(page) {
                    "闹钟" -> {
                        if (missing) Choice("精确闹钟待授权") {
                            val uri = Uri.parse("package:" + ctx.packageName)
                            try {
                                ctx.startActivity(Intent(SystemSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri))
                            } catch (_: android.content.ActivityNotFoundException) {
                                ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                            }
                        }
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
                        val list=listOf(Track("", SYSTEM_DEFAULT_RING_LABEL, "", durationMs=systemDuration),
                            Track(SILENT_RING_URI, SILENT_RING_LABEL, ""))+tracks
                        list.forEach { track ->
                            RingtoneRow(track, track.uri==(if(edit) draft.ringUri else defaultUri).ifBlank { "" }){ choose(track) }
                            Spacer(Modifier.height(14.dp))
                        }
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
                    "设置" -> Settings(alarms,tracks,defaultUri,{page=it},{ enabled ->
                        scope.launch { repository.updateAllVibration(enabled);prefs.edit().putBoolean("vibration",enabled).apply() }
                    })
                    "预览" -> PreviewCards(viewportHeight,ringtoneDisplayName(defaultUri, tracks)){ singing ->
                        RingActivity.preview(ctx,Alarm(ringUri=defaultUri,singing=singing,targetSeconds=prefs.getInt("duration",10)))
                    }
                    "权限管理" -> Permissions()
                    "关于" -> Text("SingAlarm · 跟唱闹钟\n版本 ${ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName}")
                }
                if(page!="铃声库") Spacer(Modifier.height(16.dp))
            } }
        }
        if(root) AppNav(page,side){page=it}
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
    Canvas(modifier) {
        for(i in 0..19) {
            val x=(i+0.5f)*size.width/20
            val h=(0.12f+0.75f*kotlin.math.abs(sin(i*1.9f))*sin((i+1)*Math.PI.toFloat()/21))*size.height/2
            drawLine(Color(0xffa8f1cd),Offset(x,size.height/2-h),Offset(x,size.height/2+h),size.width/36)
        }
    }
}
