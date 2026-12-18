package com.singalarm.ui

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.singalarm.data.*
import com.singalarm.analysis.DraftAnalysisState
import com.singalarm.analysis.RingtoneAnalysisCoordinator
import com.singalarm.analysis.TrackAnalysis
import com.singalarm.system.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.sin

internal fun resolveLibraryBackTarget(origin: String) = when (origin) {
    "闹钟铃声", "默认铃声" -> origin
    else -> "设置"
}

internal fun reconcileDraftRingUri(draft: Alarm, tracks: List<Track>, defaultUri: String): Alarm {
    fun available(uri: String) = resolveAlarmSoundType(uri) != AlarmSoundType.CUSTOM_AUDIO || tracks.any { it.uri == uri }
    if (available(draft.ringUri)) return draft
    return draft.copy(ringUri = defaultUri.takeIf(::available).orEmpty()).normalizeForRinging()
}

internal fun Alarm.timeText() = "%02d:%02d".format(hour, minute)

internal enum class RingtoneSelection { RANGE, ANALYZE, SELECT }

internal fun ringtoneSelection(track: Track, requiresAnalysis: Boolean): RingtoneSelection = when {
    track.status == "就绪" -> RingtoneSelection.SELECT
    !track.isClip -> RingtoneSelection.RANGE
    requiresAnalysis -> RingtoneSelection.ANALYZE
    else -> RingtoneSelection.SELECT
}

internal fun ephemeralAnalysisTarget(track: Track, analyze: Boolean, created: Boolean): String? =
    track.uri.takeIf { track.isClip && track.status != "就绪" && analyze && created }
internal fun Alarm.ruleText() = when (repeat) {
    "每隔N天" -> "每隔 ${interval} 天"
    "自定义" -> "周" + "一二三四五六日".filterIndexed { i, _ -> weekdays and (1 shl i) != 0 }
    else -> repeat
}

internal fun newAlarmDraft(
    now: LocalTime, defaultUri: String, singing: Boolean, vibration: Boolean, targetSeconds: Int
): Alarm = Alarm(
    hour = now.hour, minute = now.minute, ringUri = defaultUri, singing = singing,
    vibration = vibration, targetSeconds = targetSeconds
)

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
        "全屏响铃" -> "全屏通知"
        "通知" -> "通知"
        else -> it
    }
}

@Composable
fun AlarmApp(foregroundEntry: Int) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    var recovered by remember(ctx) { mutableStateOf(false) }
    LaunchedEffect(ctx) {
        ScheduleCoordinator.serial { LibraryDeletion(ctx).replay() }
        recovered = true
    }
    if (!recovered) return
    val dao = remember { Store.get(ctx).dao() }
    val repository = remember(ctx) { AlarmRepository(ctx) }
    val coordinator = remember { RingtoneAnalysisCoordinator.get(ctx) }
    val activeSession by RingSessionBus.activeSession.collectAsState()
    val prefs = remember { Prefs.shared(ctx) }
    val alarms by dao.observeAlarms().collectAsState(emptyList())
    val loadedTracks by remember(dao) { dao.tracks() }.collectAsState(initial = null)
    val tracks = loadedTracks.orEmpty()
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(if (prefs.getBoolean("permissionGuideShown", false)) "闹钟" else "首次授权") }
    var aboutDocument by rememberSaveable { mutableStateOf<AboutDocument?>(null) }
    var draft by rememberSaveable { mutableStateOf(Alarm()) }
    var libraryOrigin by rememberSaveable { mutableStateOf("设置") }
    var repeatDraft by rememberSaveable { mutableStateOf(Alarm()) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(Alarm()) }
    var saving by remember { mutableStateOf(false) }
    var defaultUri by remember { mutableStateOf(prefs.getString("ringUri", "") ?: "") }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { settings, key ->
            if (key == "ringUri") defaultUri = settings.getString(key, "").orEmpty()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        defaultUri = prefs.getString("ringUri", "").orEmpty()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val defaultRequest by coordinator.defaultRequest.collectAsState()
    var defaultPanel by rememberSaveable(defaultRequest?.id) { mutableStateOf<AnalysisPanel?>(null) }
    var local by rememberSaveable { mutableStateOf<RingRequest?>(null) }
    var persisted by rememberSaveable { mutableStateOf<RingRequest?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<AnalysisPanel?>(null) }
    var askedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeSource by rememberSaveable { mutableStateOf<String?>(null) }
    var defaultClip by rememberSaveable { mutableStateOf<String?>(null) }
    var alarmClips by rememberSaveable { mutableStateOf(hashMapOf<String, String>()) }
    var failedRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    fun discardAlarmClip(requestId: String?) {
        val uri = alarmClips[requestId] ?: return
        alarmClips = HashMap(alarmClips.filterKeys { it != requestId })
        scope.launch(NonCancellable) { coordinator.discardNewClip(uri) }
    }
    fun discardDefaultClip(except: String? = null) {
        val uri = defaultClip ?: return
        if (uri == except) return
        defaultClip = null
        scope.launch(NonCancellable) { coordinator.discardNewClip(uri) }
    }
    val request = local ?: persisted?.takeUnless { changed }
    val states by coordinator.draftStates.collectAsState()
    val progress by TrackAnalysis.progress.collectAsState()
    val state = states[local?.id]?.state
    fun releaseLocal(keepClip: Boolean = false) {
        local?.let {
            if (!keepClip) discardAlarmClip(it.id)
            scope.launch(NonCancellable) { coordinator.discardDraft(it.id) }
        }
        local = null
    }
    fun resetEditor(keepClip: Boolean = false) {
        releaseLocal(keepClip)
        persisted = null
        panel = null
        askedUri = null
        failedRequestId = null
        changed = false
    }
    fun selectUri(uri: String) {
        releaseLocal(keepClip = local?.target == uri)
        changed = true
        draft = draft.copy(ringUri = uri).normalizeForRinging()
        panel = null
    }
    fun previousUri(r: RingRequest): String = r.previous.takeIf { uri ->
        resolveAlarmSoundType(uri) != AlarmSoundType.CUSTOM_AUDIO || tracks.any { it.uri == uri }
    }.orEmpty()
    fun startAlarmAnalysis(uri: String, newClip: Boolean = false) {
        val previous = request?.previous ?: draft.ringUri
        val previousId = local?.id ?: failedRequestId
        val retryClip = alarmClips[previousId] == uri
        releaseLocal(keepClip = local?.target == uri)
        val next = RingRequest(uri, previous)
        if (newClip || retryClip) {
            alarmClips = HashMap(alarmClips.filterKeys { it != previousId } + (next.id to uri))
        }
        local = next
        failedRequestId = null
        askedUri = null
        panel = AnalysisPanel.PROGRESS
    }
    DisposableEffect(ctx) {
        onDispose {
            if ((ctx as? android.app.Activity)?.isFinishing == true) releaseLocal()
        }
    }
    LaunchedEffect(loadedTracks, defaultUri) {
        val current = loadedTracks ?: return@LaunchedEffect
        val ready = current.filter { it.status == "就绪" }.map { it.uri }.toSet()
        alarmClips = HashMap(alarmClips.filterValues { it !in ready })
        if (defaultClip in ready) defaultClip = null
        draft = reconcileDraftRingUri(draft, current, defaultUri)
        if (local?.let { request -> current.none { it.uri == request.target } } == true) {
            releaseLocal()
            askedUri = null
            panel = null
        }
    }
    LaunchedEffect(local?.id) {
        local?.takeUnless { panel == AnalysisPanel.FAILED }?.let { coordinator.registerDraft(it.id, it.target) }
    }
    LaunchedEffect(draft.id, alarms, persisted?.id) {
        val saved = persisted ?: return@LaunchedEffect
        val alarmId = draft.id
        val (pending, latest, failed) = Store.get(ctx).withTransaction {
            Triple(dao.pendingRingtone(alarmId), dao.alarm(alarmId), dao.track(saved.target)?.status == "分析失败")
        }
        if (persisted == saved && draft.id == alarmId && pending?.requestId != saved.id) {
            persisted = null
            if (!changed && latest != null) draft = draft.copy(ringUri = latest.ringUri)
            if (!changed && local == null && askedUri == null) {
                if (latest?.ringUri != saved.target && failed) {
                    askedUri = saved.target
                    failedRequestId = saved.id
                    panel = AnalysisPanel.FAILED
                } else panel = null
            }
        }
    }
    LaunchedEffect(local, state, askedUri) {
        val current = local ?: return@LaunchedEffect
        if (askedUri != null) return@LaunchedEffect
        if (state == DraftAnalysisState.READY && current.background) selectUri(current.target)
        else if (askedUri == null) when (state) {
            DraftAnalysisState.READY -> panel = AnalysisPanel.READY
            DraftAnalysisState.FAILED -> panel = AnalysisPanel.FAILED
            else -> Unit
        }
    }
    val displayedUri = when {
        local != null && state == DraftAnalysisState.FAILED -> previousUri(requireNotNull(local))
        local?.background == true -> defaultUri.takeUnless { it == SILENT_RING_URI }.orEmpty()
        else -> draft.ringUri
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
    LaunchedEffect(coordinator) { coordinator.recover() }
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
                val alarm = if (a.enabled) a.copy(pendingPermission=false) else a
                val edit = if (exit) ringtoneEdit(request, changed) else RingtoneEdit.Keep
                if (edit is RingtoneEdit.Background) coordinator.registerDraft(edit.requestId, edit.targetUri)
                if (!coordinator.save(alarm, edit, if (exit) local?.id else null)) toast("预约失败，已保存为待授权闹钟")
                if (exit) { resetEditor(keepClip = edit is RingtoneEdit.Background); page = "闹钟" }
            } catch (_: LibrarySongUnavailable) {
                val latest = dao.alarm(a.id)
                if (latest != null) {
                    resetEditor()
                    draft = latest
                    dialog = "恢复跟唱"
                }
            } finally { saving = false }
        }
    }
    if (dialog == "恢复跟唱") {
        val track = tracks.firstOrNull { it.uri == draft.ringUri }
        SingAlarmDialog(if (track == null) "请选择一首已分析歌曲。" else "请重新分析这首歌，或选择一首已分析歌曲。", buildList {
            add(DialogAction("取消") { dialog = "" })
            if (track != null) add(DialogAction("重新分析") {
                dialog = ""
                page = "闹钟铃声"
                if (ringtoneSelection(track, true) == RingtoneSelection.RANGE) rangeSource = track.uri
                else startAlarmAnalysis(track.uri)
            })
            add(DialogAction("选择已分析歌曲") { dialog = ""; page = "闹钟铃声" })
        }) { dialog = "" }
    }
    fun back() {
        if (saving) return
        if (page == "新增闹钟" || page == "编辑闹钟") resetEditor()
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
        "铃声库" -> resolveLibraryBackTarget(libraryOrigin)
        "关于文档" -> {
            aboutDocument = null
            "关于"
        }
        "默认铃声", "预览", "权限管理", "关于" -> "设置"
        "响铃日历" -> "重复"
        else -> if (draft.id == 0L) "新增闹钟" else "编辑闹钟"
    } }
    BackHandler(page != "闹钟") { back() }
    val root = page == "闹钟" || page == "设置"
    val editorPage = page == "新增闹钟" || page == "编辑闹钟"
    val side = if (page == "设置") 20.dp else if(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 375) 16.dp else 24.dp
    val background = when (page) {
        "设置", "权限管理", "首次授权", "关于", "关于文档" -> MaterialTheme.colorScheme.background
        else -> ProtoBackground
    }
    Column(Modifier.fillMaxSize().background(background).systemBarsPadding()) {
        if(hint.isNotEmpty()) Text(hint,Modifier.padding(horizontal=side))
        val permissionGuide = page == "首次授权"
        val headerTitle = if (permissionGuide) "权限管理" else page
        val editorCountdown = if (editorPage) {
            val now by produceState(System.currentTimeMillis()) {
                while (true) {
                    value = System.currentTimeMillis()
                    kotlinx.coroutines.delay(15000)
                }
            }
            draft.countdownLabel(now)
        } else null
        val openAddAlarm = {
            resetEditor()
            draft = newAlarmDraft(LocalTime.now(), defaultUri, singing=tracks.any{it.uri==defaultUri && it.status=="就绪"},
                vibration=prefs.getBoolean("vibration",true), targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds))
            page="新增闹钟"
        }
        if (page == "关于") AboutHeader("关于 SingAlarm") { back() }
        else if (page == "关于文档") AboutHeader(aboutDocument?.title ?: "关于 SingAlarm") { back() }
        else if (page != "铃声库") AppHeader(headerTitle, side, onBack={back()}, onAdd=openAddAlarm, onSave={
            if(page=="重复"){ draft=repeatDraft;back() }
            else if(request?.background != true && draft.soundType == AlarmSoundType.SILENT && draft.singing)
                toast("静音铃声无法用于跟唱，请关闭跟唱或更换铃声")
            else if(request?.background != true && (changed || draft.id == 0L || alarms.find { it.id == draft.id }?.singing != true) && draft.singing && tracks.none { it.uri==draft.ringUri && it.status=="就绪" })
                toast("请选择已完成旋律分析的歌曲")
            else save(draft.copy(skipAt=0),true)
        },saveEnabled=page!="重复" || repeatDraft.repeat!="自定义" || repeatDraft.weekdays!=0,
            editorCountdown = editorCountdown,
            action={
                if (page == "默认铃声" || page == "闹钟铃声") {
                    SmoothOutlinedButton(
                        onClick = { libraryOrigin = page; page = "铃声库" },
                        shape = RoundedCornerShape(10.dp),
                        accent = true,
                        border = BorderStroke(1.dp, Color(theme.border)),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(theme.card), contentColor = ProtoAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Default.FormatListBulleted, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("铃声库")
                    }
                }
            })
        val isRingtone = page=="闹钟铃声" || page=="默认铃声"
        val isAboutDoc = page=="关于文档"
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val viewportWidth = maxWidth
            val viewportHeight = maxHeight
            key(page, aboutDocument) { Column(Modifier.fillMaxSize()
                .then(if(page=="铃声库") Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientMiddle),Color(theme.gradientEnd)))) else Modifier)
                .then(if(isRingtone) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(theme.gradientStart),Color(theme.gradientEnd)))) else Modifier)
                .then(if(page=="铃声库" || isRingtone || isAboutDoc) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal=if(root || editorPage) side else if(page=="预览" || page=="铃声库" || isAboutDoc) 0.dp else if(headerTitle=="权限管理") 15.dp else 24.dp)
                .padding(top=if(root || editorPage || page=="预览" || page=="铃声库" || isAboutDoc) 0.dp else if(headerTitle=="权限管理") 14.dp else 20.dp)) {
                when(page) {
                    "闹钟" -> {
                        if (activeSession != null) Choice("返回活动响铃") { RingActivity.openActive(ctx) }
                        HomePage(alarms, tracks, edit={ alarm -> scope.launch {
                            val (latest, pending) = Store.get(ctx).withTransaction {
                                dao.alarm(alarm.id) to dao.pendingRingtone(alarm.id)
                            }
                            if (latest != null && page == "闹钟") {
                                resetEditor()
                                draft = latest.normalizeForRinging()
                                persisted = pending?.let { RingRequest(it.targetUri, it.previousUri, it.requestId, background=true, saved=true) }
                                page = "编辑闹钟"
                            }
                        }},
                        toggle={ if(it.enabled){selected=it;dialog="开关"} else save(it.copy(enabled=true,skipAt=0)) },
                        delete={a->scope.launch {coordinator.deleteAlarm(a.id)}})
                    }
                    "新增闹钟","编辑闹钟" -> Editor(draft,{ updated ->
                        val turnedOffSinging = draft.singing && !updated.singing
                        draft = updated
                        if (turnedOffSinging && request != null) selectUri(previousUri(request))
                    },{if(it=="重复") repeatDraft=draft;page=it}, tracks,{dialog="删除"},
                        displayedUri, request?.background == true)
                    "重复" -> RepeatPage(repeatDraft){repeatDraft=it}
                    "闹钟铃声","默认铃声" -> {
                        val edit=page=="闹钟铃声"
                        fun choose(track:Track) {
                            when {
                                edit && request?.target == track.uri -> panel = AnalysisPanel.PROGRESS
                                !edit && defaultRequest?.uri == track.uri -> defaultPanel = AnalysisPanel.PROGRESS
                                else -> when (ringtoneSelection(track, !edit || draft.singing)) {
                                    RingtoneSelection.RANGE -> rangeSource = track.uri
                                    RingtoneSelection.ANALYZE -> if (edit) startAlarmAnalysis(track.uri) else {
                                        discardDefaultClip(track.uri)
                                        scope.launch { coordinator.startDefault(track.uri) }
                                    }
                                    RingtoneSelection.SELECT -> if (edit) selectUri(track.uri) else {
                                        discardDefaultClip(track.uri)
                                        scope.launch { coordinator.selectDefault(track.uri) }
                                    }
                                }
                            }
                        }
                        tracks.firstOrNull { it.uri == rangeSource }?.let { source ->
                            RingtoneRangeSheet(source, dao, edit && !draft.singing, { rangeSource = null }) { clip, analyze, created ->
                                rangeSource = null
                                val ephemeral = ephemeralAnalysisTarget(clip, analyze, created)
                                if (edit) {
                                    if (analyze && clip.status != "就绪") {
                                        startAlarmAnalysis(clip.uri, newClip = ephemeral != null)
                                    } else {
                                        selectUri(clip.uri)
                                        if (!analyze) back()
                                    }
                                } else {
                                    discardDefaultClip(clip.uri)
                                    if (ephemeral != null) defaultClip = ephemeral
                                    scope.launch {
                                        if (clip.status == "就绪") coordinator.selectDefault(clip.uri)
                                        else coordinator.startDefault(clip.uri)
                                    }
                                }
                            }
                        }
                        val progressUri = if (edit) request?.takeIf { it.background }?.target
                            else defaultRequest?.takeIf { it.background }?.uri
                        if (progressUri != null) {
                            val song = ringtoneDisplayName(progressUri, tracks)
                            ListItem(
                                headlineContent = { Text("查看分析进度") },
                                supportingContent = { Text(song, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    if (edit) panel = AnalysisPanel.PROGRESS else defaultPanel = AnalysisPanel.PROGRESS
                                }.semantics {
                                    contentDescription = "查看分析进度"
                                    stateDescription = song
                                }
                            )
                        }
                        if(edit) { RingtoneVibration(draft.vibration){draft=draft.copy(vibration=it)};Spacer(Modifier.height(16.dp)) }
                        val selectedUri = if (edit) displayedUri else defaultUri
                        val row: @Composable (Track) -> Unit = { track ->
                            RingtoneRow(track, track.uri == selectedUri) { choose(track) }
                            Spacer(Modifier.height(14.dp))
                        }
                        key(page, if (edit) draft.id else null) {
                            RingtoneGroups(dao, tracks, ::choose, row)
                        }
                    }
                    "铃声库" -> if (loadedTracks != null) {
                        Library(dao, tracks, defaultUri, side, ::back) { defaultUri = it }
                    } else CircularProgressIndicator()
                    "设置","识别参数" -> Settings(page=="识别参数",alarms,tracks,defaultUri,{
                        if (it == "铃声库") libraryOrigin = "设置"
                        page = it
                    },{ enabled ->
                        scope.launch { repository.updateAllVibration(enabled);prefs.edit().putBoolean("vibration",enabled).apply() }
                    })
                    "预览" -> PreviewCards(viewportHeight,ringtoneDisplayName(defaultUri, tracks),defaultUri){ singing ->
                        RingActivity.preview(ctx,Alarm(ringUri=defaultUri,singing=singing,targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds)),settingsBars=true)
                    }
                    "首次授权", "权限管理" -> {
                        Permissions(firstLaunch = permissionGuide)
                        if (permissionGuide) SmoothTextButton(onClick = { back() }) { Text("进入闹钟") }
                    }
                    "关于" -> AboutScreen { doc ->
                        aboutDocument = doc
                        page = "关于文档"
                    }
                    "关于文档" -> aboutDocument?.let { AboutDocumentScreen(it) }
                }
                if(page!="铃声库" && !isAboutDoc) Spacer(Modifier.height(16.dp))
            } }
            if (page == "闹钟") {
                DraggableAddAlarmBall(
                    prefs = prefs,
                    stageWidth = viewportWidth,
                    stageHeight = viewportHeight,
                    onClick = openAddAlarm
                )
            }
        }
        if(page=="识别参数") SmoothButton(onClick={
            val track = tracks.firstOrNull { it.uri==defaultUri && it.status=="就绪" }
                ?: tracks.firstOrNull { it.status=="就绪" }
            if(track == null) toast("请先在铃声库完成一首歌曲的旋律分析")
            else RingActivity.preview(ctx,Alarm(ringUri=track.uri,singing=true,targetSeconds=prefs.getInt("duration",10).coerceIn(SettingsRanges.durationSeconds)))
        },modifier=Modifier.fillMaxWidth().padding(horizontal=side,vertical=8.dp).height(52.dp),shape=RoundedCornerShape(26.dp)){
            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text("测试识别效果")
        }
        if(root) AppNav(page){page=it}
    }
    val target = askedUri ?: request?.target
    if (page == "默认铃声") {
        val active = defaultRequest
        val uri = active?.uri
        val visible = when {
            active == null || (active.background && defaultPanel == null) -> null
            active.state == DraftAnalysisState.FAILED -> AnalysisPanel.FAILED
            active.state == DraftAnalysisState.READY -> AnalysisPanel.READY
            else -> defaultPanel ?: AnalysisPanel.PROGRESS
        }
        if (uri != null && visible != null) {
            val track = tracks.firstOrNull { it.uri == uri }
            RingtoneAnalysisDialog(visible, ringtoneDisplayName(uri, tracks), active?.background == true,
                progress[uri] ?: 0.takeIf { track?.status == "分析中" }, track?.detail.orEmpty(),
                show = { defaultPanel = it },
                start = {
                    discardDefaultClip(uri)
                    scope.launch { coordinator.startDefault(uri, active?.id) }
                },
                cancel = { active?.let {
                    if (defaultClip == it.uri) discardDefaultClip()
                    scope.launch { coordinator.cancelDefault(it.id) }
                } },
                use = { active?.let { scope.launch { coordinator.confirmDefault(it.id) } } },
                handoff = { active?.let { scope.launch { coordinator.backgroundDefault(it.id) } }; defaultPanel = null },
                currentDefault = ringtoneDisplayName(defaultUri, tracks))
        }
    }
    panel?.takeIf { target != null && candidate == null && page in listOf("闹钟铃声", "新增闹钟", "编辑闹钟") }?.let { current ->
        val uri = requireNotNull(target)
        val track = tracks.firstOrNull { it.uri == uri }
        RingtoneAnalysisDialog(current, ringtoneDisplayName(uri, tracks), request?.background == true,
            progress[uri] ?: 0.takeIf { track?.status == "分析中" }, track?.detail.orEmpty(),
            show = { next ->
                panel = next
                if (next == null) askedUri = null
            },
            start = { startAlarmAnalysis(uri) },
            cancel = {
                if (current != AnalysisPanel.ASK) discardAlarmClip(failedRequestId ?: request?.id)
                failedRequestId = null
                if (askedUri == null && request != null) {
                    if (request.saved) {
                        val alarmId = draft.id
                        scope.launch(NonCancellable) { coordinator.cancelSaved(alarmId, request.id) }
                    }
                    else if (request.background && persisted == null) selectUri(previousUri(request))
                    releaseLocal()
                }
                askedUri = null
                panel = null
                if (current == AnalysisPanel.FAILED) page = "闹钟铃声"
            },
            use = { selectUri(uri) },
            handoff = {
                local = local?.copy(background = true)
                panel = null
            })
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
    if (dialog == "删除") AlertDialog(onDismissRequest={dialog=""},title={ Text("删除闹钟？") },
        text={ Text("删除后无法撤销。") },
        confirmButton={ SmoothTextButton({scope.launch{coordinator.deleteAlarm(draft.id);resetEditor();page="闹钟"};dialog=""}){Text("删除")} },
        dismissButton={SmoothTextButton({dialog=""},accent=false){Text("取消")}})
    else if (dialog == "开关") androidx.compose.ui.window.Dialog(onDismissRequest = { dialog = "" }) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color(theme.card)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(selected.timeText() + " 闹钟", Modifier.padding(top = 8.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.titleMedium)
                AlarmActionRow(if (selected.skipAt > System.currentTimeMillis()) "恢复下次响铃" else "跳过下一次响铃") {
                    val now = System.currentTimeMillis()
                    val skip = if (selected.skipAt > now) 0L else selected.nextOccurrence(now) ?: 0L
                    save(selected.copy(skipAt = skip, enabled = selected.repeat != "仅一次" || skip == 0L))
                    dialog = ""
                }
                AlarmActionRow("完全关闭闹钟") {
                    save(selected.copy(enabled = false, skipAt = 0))
                    dialog = ""
                }
                SmoothTextButton(onClick = { dialog = "" }, accent = false) {
                    Text("取消", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun AlarmActionRow(label: String, onClick: () -> Unit) {
    SmoothButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        accent = false,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(LocalAppTheme.current.border).copy(alpha = 0.35f),
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun Toggle(label:String, value:Boolean, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f)); SingSwitch(checked = value, onCheckedChange = change)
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
