package com.singalarm.ui

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.*
import androidx.room.withTransaction
import com.singalarm.R
import com.singalarm.analysis.DraftAnalysisState
import com.singalarm.analysis.RingtoneAnalysisCoordinator
import com.singalarm.analysis.TrackAnalysis
import com.singalarm.data.*
import com.singalarm.system.*
import com.singalarm.ui.onboarding.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import kotlin.math.sin

internal enum class AppPage(@StringRes val titleRes: Int) {
    ALARMS(R.string.page_alarms),
    SETTINGS(R.string.page_settings),
    ADD_ALARM(R.string.page_add_alarm),
    EDIT_ALARM(R.string.page_edit_alarm),
    REPEAT(R.string.page_repeat),
    LIBRARY(R.string.page_library),
    RECOGNITION(R.string.page_recognition),
    PREVIEW(R.string.page_preview),
    FIRST_PERMISSION(R.string.page_permissions),
    PERMISSIONS(R.string.page_permissions),
    ABOUT(R.string.about_header_title),
    ABOUT_DOC(R.string.about_header_title),
    DIAGNOSTICS(R.string.page_diagnostics),
    RING_CALENDAR(R.string.page_ring_calendar)
}

internal fun resolveLibraryBackTarget(origin: AppPage): AppPage = when (origin) {
    AppPage.ADD_ALARM, AppPage.EDIT_ALARM -> origin
    else -> AppPage.SETTINGS
}

internal fun reconcileDefaultRingUri(defaultUri: String, tracks: List<Track>): String {
    if (defaultUri.isBlank()) return ""
    return if (tracks.any { it.uri == defaultUri && TrackStatus.isReady(it.status) }) defaultUri else ""
}

internal fun reconcileDraftRingUri(draft: Alarm, tracks: List<Track>, defaultUri: String): Alarm {
    fun available(uri: String) = resolveAlarmSoundType(uri) != AlarmSoundType.CUSTOM_AUDIO || tracks.any { it.uri == uri }
    if (available(draft.ringUri)) return draft
    return draft.copy(ringUri = defaultUri.takeIf(::available).orEmpty()).normalizeForRinging()
}

internal fun Alarm.timeText() = "%02d:%02d".format(hour, minute)

internal enum class RingtoneSelection { RANGE, ANALYZE, SELECT }

internal fun ringtoneSelection(track: Track, requiresAnalysis: Boolean): RingtoneSelection = when {
    TrackStatus.isReady(track.status) -> RingtoneSelection.SELECT
    requiresAnalysis -> RingtoneSelection.ANALYZE
    else -> RingtoneSelection.SELECT
}

internal fun ephemeralAnalysisTarget(track: Track, analyze: Boolean, created: Boolean): String? =
    track.uri.takeIf { track.isClip && !TrackStatus.isReady(track.status) && analyze && created }

internal fun Alarm.ruleText(context: Context): String = when (AlarmRepeat.normalize(repeat)) {
    AlarmRepeat.ONCE -> context.getString(R.string.repeat_once)
    AlarmRepeat.DAILY -> context.getString(R.string.repeat_daily)
    AlarmRepeat.WEEKDAYS -> context.getString(R.string.repeat_weekdays)
    AlarmRepeat.WEEKENDS -> context.getString(R.string.repeat_weekends)
    AlarmRepeat.INTERVAL_DAYS -> context.getString(R.string.repeat_every_n_days_value, interval)
    AlarmRepeat.CUSTOM -> {
        val sep = context.getString(R.string.list_separator)
        WEEKDAY_DISPLAY_ORDER
            .filter { i -> (weekdays and (1 shl i)) != 0 }
            .joinToString(sep) { i -> context.getString(WEEKDAY_LABEL_RES[i]) }
    }
    else -> repeat
}

internal fun newAlarmDraft(
    now: LocalTime, defaultUri: String, singing: Boolean = false, vibration: Boolean, targetSeconds: Int
): Alarm = Alarm(
    hour = now.hour, minute = now.minute, ringUri = defaultUri, singing = singing,
    vibration = vibration, targetSeconds = targetSeconds
)

@Composable
internal fun Choice(name: String, value: String = "", click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 54.dp).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f)); Text(value, color = MaterialTheme.colorScheme.primary)
        Icon(SingAlarmIcons.ChevronRight, null, Modifier.size(SingAlarmIconSize.Medium), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun List<RequiredPermission>.permissionLabels(context: Context): String =
    joinToString(context.getString(R.string.list_separator)) { context.getString(it.labelRes) }

private enum class AlarmDialogKind { RESTORE_SINGING, DELETE, SWITCH }

@Composable
fun AlarmApp(foregroundEntry: Int) {
    val theme = LocalAppTheme.current
    val ctx = LocalContext.current
    var recovered by remember(ctx) { mutableStateOf(false) }
    LaunchedEffect(ctx) {
        ScheduleCoordinator.serial {
            LibraryDeletion(ctx).replay()
            BuiltinRingtones.ensureSeeded(ctx, Store.get(ctx).dao())
            BuiltinRingtones.migrateLegacyPracticeTrack(ctx)
        }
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
    var page by rememberSaveable {
        mutableStateOf(if (prefs.getBoolean("permissionGuideShown", false)) AppPage.ALARMS else AppPage.FIRST_PERMISSION)
    }
    var aboutDocument by rememberSaveable { mutableStateOf<AboutDocument?>(null) }
    var draft by rememberSaveable { mutableStateOf(Alarm()) }
    var libraryOrigin by rememberSaveable { mutableStateOf(AppPage.SETTINGS) }
    var repeatDraft by rememberSaveable { mutableStateOf(Alarm()) }
    var dialog by rememberSaveable { mutableStateOf<AlarmDialogKind?>(null) }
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
    var local by rememberSaveable { mutableStateOf<RingRequest?>(null) }
    var persisted by rememberSaveable { mutableStateOf<RingRequest?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }
    var panel by rememberSaveable { mutableStateOf<AnalysisPanel?>(null) }
    var askedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var alarmClips by rememberSaveable { mutableStateOf(hashMapOf<String, String>()) }
    var failedRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    fun discardAlarmClip(requestId: String?) {
        val uri = alarmClips[requestId] ?: return
        alarmClips = HashMap(alarmClips.filterKeys { it != requestId })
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
        val reconciledDefault = reconcileDefaultRingUri(defaultUri, current)
        if (reconciledDefault != defaultUri) {
            prefs.edit().putString("ringUri", reconciledDefault).apply()
            defaultUri = reconciledDefault
        }
        val ready = current.filter { TrackStatus.isReady(it.status) }.map { it.uri }.toSet()
        alarmClips = HashMap(alarmClips.filterValues { it !in ready })
        draft = reconcileDraftRingUri(draft, current, reconciledDefault)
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
            Triple(dao.pendingRingtone(alarmId), dao.alarm(alarmId), TrackStatus.isFailed(dao.track(saved.target)?.status.orEmpty()))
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
        tracks.filter { TrackStatus.isUnanalyzed(it.status) && it.durationMs <= 0 }.forEach { track ->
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
    LaunchedEffect(coordinator) { coordinator.recover() }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    var candidate by rememberSaveable { mutableStateOf<Alarm?>(null) }
    var origin by rememberSaveable { mutableStateOf(AppPage.ALARMS) }
    var exitAfterSave by rememberSaveable { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    val onboardingRegistry = remember { OnboardingRegistry() }
    val onboardingStore = remember(prefs) { OnboardingStore(SharedPrefsOnboardingPreferences(prefs)) }
    var onboardingVersion by remember { mutableIntStateOf(0) }
    val onboardingStepByPage = remember { mutableStateMapOf<OnboardingPageKey, Int>() }
    LaunchedEffect(foregroundEntry) {
        if (page == AppPage.FIRST_PERMISSION) prefs.edit().putBoolean("permissionGuideShown", true).apply()
        else if (foregroundEntry > 0) {
            val needsMic = dao.alarms().any { it.singing && (it.enabled || it.pendingPermission) }
            val access = AlarmAccess.read(ctx)
            val absent = (access.missing(needsMic) + access.recommendedMissing()).distinct()
            if (absent.isNotEmpty()) {
                hint = ctx.getString(R.string.home_pending_permissions_banner, absent.permissionLabels(ctx))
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
                val alarm = if (a.enabled) a.copy(pendingPermission = false) else a
                val edit = if (exit) ringtoneEdit(request, changed) else RingtoneEdit.Keep
                if (edit is RingtoneEdit.Background) coordinator.registerDraft(edit.requestId, edit.targetUri)
                if (!coordinator.save(alarm, edit, if (exit) local?.id else null)) {
                    toast(ctx.getString(R.string.alarm_save_schedule_failed_toast))
                }
                if (exit) {
                    onboardingStore.markAlarmCreated()
                    onboardingVersion++
                    resetEditor(keepClip = edit is RingtoneEdit.Background)
                    page = AppPage.ALARMS
                }
            } catch (_: LibrarySongUnavailable) {
                val latest = dao.alarm(a.id)
                if (latest != null) {
                    resetEditor()
                    draft = latest
                    dialog = AlarmDialogKind.RESTORE_SINGING
                }
            } finally { saving = false }
        }
    }
    if (dialog == AlarmDialogKind.RESTORE_SINGING) {
        val track = tracks.firstOrNull { it.uri == draft.ringUri }
        RestoreSingingDialog(
            canReanalyze = track != null,
            onReanalyze = {
                dialog = null
                if (track != null) {
                    libraryOrigin = if (draft.id == 0L) AppPage.ADD_ALARM else AppPage.EDIT_ALARM
                    page = AppPage.LIBRARY
                    startAlarmAnalysis(track.uri)
                }
            },
            onChooseSong = {
                dialog = null
                libraryOrigin = if (draft.id == 0L) AppPage.ADD_ALARM else AppPage.EDIT_ALARM
                page = AppPage.LIBRARY
            },
            onDismiss = { dialog = null }
        )
    }
    fun back() {
        if (saving) return
        if (page == AppPage.ADD_ALARM || page == AppPage.EDIT_ALARM) resetEditor()
        if (page == AppPage.PERMISSIONS && candidate != null) {
            page = origin
            val alarm = requireNotNull(candidate)
            if (AlarmAccess.read(ctx).missing(alarm.singing).isEmpty()) {
                candidate = null
                save(alarm, exitAfterSave)
            }
            return
        }
        page = when (page) {
            AppPage.FIRST_PERMISSION -> AppPage.ALARMS
            AppPage.RECOGNITION -> AppPage.SETTINGS
            AppPage.ADD_ALARM, AppPage.EDIT_ALARM, AppPage.SETTINGS -> AppPage.ALARMS
            AppPage.LIBRARY -> resolveLibraryBackTarget(libraryOrigin)
            AppPage.ABOUT_DOC -> {
                aboutDocument = null
                AppPage.ABOUT
            }
            AppPage.PREVIEW, AppPage.PERMISSIONS, AppPage.ABOUT, AppPage.DIAGNOSTICS -> AppPage.SETTINGS
            AppPage.RING_CALENDAR -> AppPage.REPEAT
            else -> if (draft.id == 0L) AppPage.ADD_ALARM else AppPage.EDIT_ALARM
        }
    }
    BackHandler(page != AppPage.ALARMS) { back() }
    val root = page == AppPage.ALARMS || page == AppPage.SETTINGS
    val editorPage = page == AppPage.ADD_ALARM || page == AppPage.EDIT_ALARM
    val side = if (page == AppPage.SETTINGS) 20.dp else if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 375) 16.dp else 24.dp
    val background = when (page) {
        AppPage.SETTINGS, AppPage.PERMISSIONS, AppPage.FIRST_PERMISSION, AppPage.ABOUT, AppPage.ABOUT_DOC ->
            MaterialTheme.colorScheme.background
        else -> ProtoBackground
    }
    var suppressedOnboardingPage by remember { mutableStateOf<OnboardingPageKey?>(null) }
    val onboardingKey = page.toOnboardingKey()
    LaunchedEffect(onboardingKey) {
        if (onboardingKey != suppressedOnboardingPage) suppressedOnboardingPage = null
    }
    val isBlockedByDialog = panel != null || candidate != null || dialog != null ||
        (onboardingKey != null && onboardingKey == suppressedOnboardingPage)
    val showOnboardingIntro = remember(onboardingKey, isBlockedByDialog, onboardingVersion) {
        onboardingStore.shouldAskIntro(onboardingKey, isBlockedByDialog)
    }
    val onboardingSteps = remember(onboardingKey, isBlockedByDialog, onboardingVersion, onboardingRegistry.availableIds) {
        if (onboardingKey != null && onboardingStore.shouldShow(onboardingKey, isBlockedByDialog)) {
            onboardingStore.resolveSteps(onboardingKey, onboardingRegistry.availableIds)
        } else emptyList()
    }
    val onboardingStepIndex = onboardingKey?.let { onboardingStepByPage[it] ?: 0 } ?: 0
    val finishCurrentOnboarding = {
        val key = onboardingKey
        if (key != null) {
            if (key == OnboardingPageKey.EDITOR) {
                suppressedOnboardingPage = OnboardingPageKey.EDITOR
            } else {
                onboardingStore.markSeen(key)
            }
            onboardingStepByPage.remove(key)
            onboardingVersion++
        }
    }
    SideEffect {
        onboardingRegistry.onActionCompleted = { completedStepId ->
            val key = onboardingKey
            if (key != null && onboardingSteps.isNotEmpty()) {
                val safeIdx = onboardingStepIndex.coerceIn(0, onboardingSteps.lastIndex)
                if (onboardingSteps[safeIdx].stepId == completedStepId) {
                    if (safeIdx >= onboardingSteps.lastIndex) {
                        finishCurrentOnboarding()
                    } else {
                        onboardingStepByPage[key] = safeIdx + 1
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalOnboardingRegistry provides onboardingRegistry) {
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(background).systemBarsPadding()) {
        if (hint.isNotEmpty()) Text(hint, Modifier.padding(horizontal = side))
        val permissionGuide = page == AppPage.FIRST_PERMISSION
        val headerPage = if (permissionGuide) AppPage.PERMISSIONS else page
        val effectiveDefaultUri = BuiltinRingtones.effectiveDefaultUri(defaultUri)
        val openAddAlarm = {
            if (onboardingKey == OnboardingPageKey.ALARMS && onboardingSteps.isNotEmpty()) {
                onboardingStore.markSeen(OnboardingPageKey.ALARMS)
                onboardingStepByPage.remove(OnboardingPageKey.ALARMS)
                onboardingVersion++
            }
            resetEditor()
            draft = newAlarmDraft(LocalTime.now(), effectiveDefaultUri, singing = false,
                vibration = prefs.getBoolean("vibration", true), targetSeconds = prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds))
            onboardingStepByPage[OnboardingPageKey.EDITOR] = 0
            page = AppPage.ADD_ALARM
        }
        val saveEditor = {
            val effectiveDraftUri = BuiltinRingtones.effectiveDefaultUri(draft.ringUri)
            if (request?.background != true && draft.soundType == AlarmSoundType.SILENT && draft.singing)
                toast(ctx.getString(R.string.alarm_silent_cannot_sing_toast))
            else if (request?.background != true && (changed || draft.id == 0L || alarms.find { it.id == draft.id }?.singing != true) &&
                draft.singing && !BuiltinRingtones.isBuiltinUri(effectiveDraftUri) &&
                tracks.none { it.uri == draft.ringUri && TrackStatus.isReady(it.status) })
                toast(ctx.getString(R.string.alarm_select_analyzed_song_toast))
            else save(draft.copy(skipAt = 0), true)
        }
        if (page == AppPage.ABOUT) AboutHeader(stringResource(R.string.about_header_title)) { back() }
        else if (page == AppPage.ABOUT_DOC) AboutHeader(aboutDocument?.let { stringResource(it.titleRes) } ?: stringResource(R.string.about_header_title)) { back() }
        else if (page != AppPage.LIBRARY && !editorPage) AppHeader(headerPage, side, onBack = { back() }, onAdd = openAddAlarm, onSave = {
            if (page == AppPage.REPEAT) { draft = repeatDraft; back() }
        }, saveEnabled = page != AppPage.REPEAT || AlarmRepeat.normalize(repeatDraft.repeat) != AlarmRepeat.CUSTOM || repeatDraft.weekdays != 0)
        val isAboutDoc = page == AppPage.ABOUT_DOC
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val viewportWidth = maxWidth
            val viewportHeight = maxHeight
            key(page, aboutDocument) {
                val pageScrollState = rememberScrollState()
                Column(Modifier.fillMaxSize()
                .then(if (page == AppPage.LIBRARY) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(theme.gradientStart), Color(theme.gradientMiddle), Color(theme.gradientEnd)))) else Modifier)
                .then(if (page == AppPage.LIBRARY || isAboutDoc) Modifier else Modifier.verticalScroll(pageScrollState))
                .padding(horizontal = if (root || editorPage) side else if (page == AppPage.PREVIEW || page == AppPage.LIBRARY || isAboutDoc) 0.dp else if (headerPage == AppPage.PERMISSIONS) 15.dp else 24.dp)
                .padding(top = if (root || editorPage || page == AppPage.PREVIEW || page == AppPage.LIBRARY || isAboutDoc) 0.dp else if (headerPage == AppPage.PERMISSIONS) 14.dp else 20.dp)) {
                when (page) {
                    AppPage.ALARMS -> {
                        if (activeSession != null) Choice(stringResource(R.string.home_return_active_ring)) { RingActivity.openActive(ctx) }
                        HomePage(alarms, tracks, edit = { alarm -> scope.launch {
                            val (latest, pending) = Store.get(ctx).withTransaction {
                                dao.alarm(alarm.id) to dao.pendingRingtone(alarm.id)
                            }
                            if (latest != null && page == AppPage.ALARMS) {
                                resetEditor()
                                draft = latest.normalizeForRinging()
                                persisted = pending?.let { RingRequest(it.targetUri, it.previousUri, it.requestId, background = true, saved = true) }
                                page = AppPage.EDIT_ALARM
                            }
                        }},
                        toggle = { if (it.enabled) { selected = it; dialog = AlarmDialogKind.SWITCH } else save(it.copy(enabled = true, skipAt = 0)) },
                        delete = { a -> scope.launch { coordinator.deleteAlarm(a.id) } })
                    }
                    AppPage.ADD_ALARM, AppPage.EDIT_ALARM -> Editor(draft, { updated ->
                        val turnedOffSinging = draft.singing && !updated.singing
                        draft = updated
                        if (turnedOffSinging && request != null) selectUri(previousUri(request))
                    }, { targetPage ->
                        if (targetPage == AppPage.REPEAT) repeatDraft = draft
                        if (targetPage == AppPage.LIBRARY) libraryOrigin = page
                        page = targetPage
                    }, tracks, { dialog = AlarmDialogKind.DELETE },
                        onSave = saveEditor,
                        displayedUri = displayedUri,
                        analyzing = request?.background == true)
                    AppPage.REPEAT -> RepeatPage(repeatDraft) { repeatDraft = it }
                    AppPage.LIBRARY -> if (loadedTracks != null) {
                        val edit = libraryOrigin == AppPage.ADD_ALARM || libraryOrigin == AppPage.EDIT_ALARM
                        val progressUri = if (edit) request?.takeIf { it.background }?.target else null
                        val progressSong = progressUri?.let { ringtoneDisplayName(ctx, it, tracks) }
                        Library(
                            dao = dao,
                            tracks = tracks,
                            defaultUri = effectiveDefaultUri,
                            selectedUri = if (edit) BuiltinRingtones.effectiveDefaultUri(displayedUri).takeUnless { displayedUri == SILENT_RING_URI }.orEmpty() else "",
                            side = side,
                            onBack = ::back,
                            onSelectTrack = { track ->
                                if (edit) {
                                    if (request?.target == track.uri) panel = AnalysisPanel.PROGRESS
                                    else when (ringtoneSelection(track, draft.singing)) {
                                        RingtoneSelection.ANALYZE -> startAlarmAnalysis(track.uri)
                                        RingtoneSelection.SELECT, RingtoneSelection.RANGE -> selectUri(track.uri)
                                    }
                                }
                            },
                            defaultChanged = { defaultUri = it },
                            progressBannerSong = progressSong,
                            onOpenProgressBanner = {
                                if (edit) panel = AnalysisPanel.PROGRESS
                            },
                            selectionMode = edit
                        )
                    } else CircularProgressIndicator()
                    AppPage.SETTINGS, AppPage.RECOGNITION -> Settings(page == AppPage.RECOGNITION, alarms, tracks, effectiveDefaultUri, { targetPage ->
                        if (targetPage == AppPage.LIBRARY) libraryOrigin = AppPage.SETTINGS
                        page = targetPage
                    }, { enabled ->
                        scope.launch { repository.updateAllVibration(enabled); prefs.edit().putBoolean("vibration", enabled).apply() }
                    }, onResetOnboarding = {
                        suppressedOnboardingPage = OnboardingPageKey.SETTINGS
                        onboardingStore.resetAll()
                        onboardingStepByPage.clear()
                        onboardingVersion++
                    })
                    AppPage.PREVIEW -> PreviewCards(viewportHeight, ringtoneDisplayName(ctx, effectiveDefaultUri, tracks), effectiveDefaultUri) { singing ->
                        RingActivity.preview(ctx, Alarm(ringUri = effectiveDefaultUri, singing = singing, targetSeconds = prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds)), settingsBars = true)
                    }
                    AppPage.FIRST_PERMISSION, AppPage.PERMISSIONS -> {
                        Permissions(
                            firstLaunch = permissionGuide,
                            onOpenDiagnostics = { page = AppPage.DIAGNOSTICS }
                        )
                        if (permissionGuide) SmoothTextButton(onClick = { back() }) { Text(stringResource(R.string.perm_enter_alarms)) }
                    }
                    AppPage.DIAGNOSTICS -> DiagnosticLogScreen()
                    AppPage.ABOUT -> AboutScreen { doc ->
                        aboutDocument = doc
                        page = AppPage.ABOUT_DOC
                    }
                    AppPage.ABOUT_DOC -> aboutDocument?.let { AboutDocumentScreen(it) }
                    AppPage.RING_CALENDAR -> Unit
                }
                if (page != AppPage.LIBRARY && !isAboutDoc) Spacer(Modifier.height(16.dp))
            } }
            if (page == AppPage.ALARMS) {
                DraggableAddAlarmBall(
                    prefs = prefs,
                    stageWidth = viewportWidth,
                    stageHeight = viewportHeight,
                    onClick = openAddAlarm
                )
            }
        }
        if (page == AppPage.RECOGNITION) SmoothButton(onClick = {
            val track = tracks.firstOrNull { it.uri == effectiveDefaultUri && TrackStatus.isReady(it.status) }
                ?: tracks.firstOrNull { TrackStatus.isReady(it.status) }
            if (track == null) toast(ctx.getString(R.string.alarm_test_recognition_need_song_toast))
            else RingActivity.preview(ctx, Alarm(ringUri = track.uri, singing = true, targetSeconds = prefs.getInt("duration", 10).coerceIn(SettingsRanges.durationSeconds)))
        }, modifier = Modifier.fillMaxWidth().padding(horizontal = side, vertical = 8.dp).height(52.dp), shape = RoundedCornerShape(26.dp)) {
            Icon(SingAlarmIcons.MicFilled, contentDescription = null, modifier = Modifier.size(SingAlarmIconSize.Medium))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.alarm_test_recognition_button))
        }
        if (root) AppNav(page) { page = it }
    }
    OnboardingIntroPrompt(
        visible = showOnboardingIntro,
        onAccept = {
            onboardingStore.markIntroConfirmed()
            onboardingVersion++
        },
        onDecline = {
            onboardingStore.markIntroConfirmed()
            onboardingStore.markSeen(OnboardingPageKey.ALARMS)
            onboardingVersion++
        },
        onDisableAll = {
            onboardingStore.disableAll()
            onboardingVersion++
        }
    )
    OnboardingOverlay(
        visible = onboardingSteps.isNotEmpty(),
        steps = onboardingSteps,
        stepIndex = onboardingStepIndex,
        registry = onboardingRegistry,
        onStepChange = { nextIndex ->
            if (onboardingKey != null) onboardingStepByPage[onboardingKey] = nextIndex
        },
        onComplete = finishCurrentOnboarding,
        onSkipPage = finishCurrentOnboarding,
        onDisableAll = {
            onboardingStore.disableAll()
            onboardingStepByPage.clear()
            onboardingVersion++
        }
    )
    }
    }
    val target = askedUri ?: request?.target
    val libraryAlarmMode = libraryOrigin == AppPage.ADD_ALARM || libraryOrigin == AppPage.EDIT_ALARM
    panel?.takeIf { target != null && candidate == null && (page in listOf(AppPage.ADD_ALARM, AppPage.EDIT_ALARM) || (page == AppPage.LIBRARY && libraryAlarmMode)) }?.let { current ->
        val uri = requireNotNull(target)
        val track = tracks.firstOrNull { it.uri == uri }
        RingtoneAnalysisDialog(current, ringtoneDisplayName(ctx, uri, tracks), request?.background == true,
            progress[uri] ?: 0.takeIf { TrackStatus.isAnalyzing(track?.status.orEmpty()) }, track?.detail.orEmpty(),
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
                if (current == AnalysisPanel.FAILED) {
                    libraryOrigin = if (draft.id == 0L) AppPage.ADD_ALARM else AppPage.EDIT_ALARM
                    page = AppPage.LIBRARY
                }
            },
            use = { selectUri(uri) },
            handoff = {
                local = local?.copy(background = true)
                panel = null
            })
    }
    candidate?.takeIf { page != AppPage.PERMISSIONS }?.let { alarm ->
        SingAlarmDialog(
            stringResource(R.string.alarm_permission_required_title, AlarmAccess.read(ctx).missing(alarm.singing).permissionLabels(ctx)),
            listOf(
                DialogAction(stringResource(R.string.alarm_permission_go_grant)) { page = AppPage.PERMISSIONS },
                DialogAction(stringResource(R.string.alarm_permission_save_disabled)) {
                    candidate = null
                    save(alarm.copy(enabled = false, pendingPermission = true), exitAfterSave)
                },
                DialogAction(stringResource(R.string.common_cancel)) { candidate = null }
            )
        ) { candidate = null }
    }
    if (dialog == AlarmDialogKind.DELETE) AlertDialog(
        onDismissRequest = { dialog = null },
        title = { Text(stringResource(R.string.alarm_delete_title)) },
        text = { Text(stringResource(R.string.alarm_delete_message)) },
        confirmButton = { SmoothTextButton({ scope.launch { coordinator.deleteAlarm(draft.id); resetEditor(); page = AppPage.ALARMS }; dialog = null }) { Text(stringResource(R.string.common_delete)) } },
        dismissButton = { SmoothTextButton({ dialog = null }, accent = false) { Text(stringResource(R.string.common_cancel)) } }
    )
    else if (dialog == AlarmDialogKind.SWITCH) {
        val now = System.currentTimeMillis()
        AlarmSwitchDialog(
            timeText = selected.timeText(),
            skipped = selected.skipAt > now,
            onToggleSkip = {
                val clickNow = System.currentTimeMillis()
                val skip = if (selected.skipAt > clickNow) 0L else selected.nextOccurrence(clickNow) ?: 0L
                save(selected.copy(skipAt = skip, enabled = !AlarmRepeat.isOnce(selected.repeat) || skip == 0L))
                dialog = null
            },
            onTurnOff = {
                save(selected.copy(enabled = false, skipAt = 0))
                dialog = null
            },
            onDismiss = { dialog = null }
        )
    }
}

@Composable
internal fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); SingSwitch(checked = value, onCheckedChange = change)
    }
}

@Composable
internal fun Spectrum(modifier: Modifier) {
    val theme = LocalAppTheme.current
    Canvas(modifier) {
        for (i in 0..19) {
            val x = (i + 0.5f) * size.width / 20
            val h = (0.12f + 0.75f * kotlin.math.abs(sin(i * 1.9f)) * sin((i + 1) * Math.PI.toFloat() / 21)) * size.height / 2
            drawLine(Color(theme.accent), Offset(x, size.height / 2 - h), Offset(x, size.height / 2 + h), size.width / 36)
        }
    }
}
