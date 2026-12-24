package com.singalarm.analysis

import android.content.Context
import androidx.room.withTransaction
import com.singalarm.audio.MelodyTemplate
import com.singalarm.data.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun cleanInterruptedWrites(directory: File) {
    directory.listFiles()?.filter {
        it.isFile && it.name.startsWith("melody-") && it.name.endsWith(".tmp")
    }?.forEach { check(it.delete()) { "无法清理临时模板" } }
}

internal interface AnalysisStorage {
    fun pendingDefault(): DefaultRequest?
    fun writeDefault(selected: String?, pending: DefaultRequest?)
    suspend fun clean()
    suspend fun tracks(): List<Track>
    suspend fun track(uri: String): Track?
    suspend fun reset(track: Track)
    suspend fun ready(track: Track): Boolean
    suspend fun submit(track: Track): Job
    suspend fun cancel(uri: String)
    suspend fun discardClip(uri: String)
    suspend fun rename(uri: String, name: String)
    suspend fun library(): List<String>
    suspend fun request(track: Track, restart: Boolean)
    suspend fun clearLibrary(uri: String)
    suspend fun pending(): List<PendingRingtone>
    suspend fun resolve(id: Long, requestId: String, success: Boolean)
    suspend fun save(alarm: Alarm, edit: RingtoneEdit): Boolean
    suspend fun delete(id: Long)
}

private class RoomAnalysisStorage(private val ctx: Context) : AnalysisStorage {
    private val prefs = Prefs.shared(ctx)
    override fun pendingDefault(): DefaultRequest? {
        val id = prefs.getString("defaultAnalysisId", null) ?: return null
        val uri = prefs.getString("defaultAnalysisUri", null) ?: return null
        return DefaultRequest(id, uri, background = true)
    }
    override fun writeDefault(selected: String?, pending: DefaultRequest?) {
        val edit = prefs.edit().putString("defaultAnalysisId", pending?.id)
            .putString("defaultAnalysisUri", pending?.uri)
        if (selected != null) edit.putString("ringUri", selected)
        edit.apply()
    }
    private val store = Store.get(ctx)
    private val dao = store.dao()
    private val alarms = AlarmRepository(ctx)

    override suspend fun clean() {
        cleanInterruptedWrites(File(ctx.filesDir, "templates"))
        cleanInterruptedClips(Prefs.clipsDir(ctx))
    }
    override suspend fun tracks() = dao.tracks().first()
    override suspend fun track(uri: String) = dao.track(uri)
    override suspend fun reset(track: Track) = dao.putTrack(track.copy(status = TrackStatus.UNANALYZED, detail = ""))
    override suspend fun ready(track: Track): Boolean {
        if (BuiltinRingtones.isBuiltinUri(track.uri)) {
            val file = Prefs.template(ctx, track.uri)
            if (!file.isFile || runCatching { MelodyTemplate.load(file) }.isFailure) {
                BuiltinRingtones.copyTemplateTo(ctx, track.uri, file)
            }
            return true
        }
        if (!TrackStatus.isReady(track.status)) return false
        try {
            MelodyTemplate.load(Prefs.template(ctx, track.uri))
            return true
        } catch (_: IOException) {
        } catch (_: IllegalArgumentException) {
        }
        reset(track)
        return false
    }
    // Analysis writes snapshots across several transactions while a clip can be renamed.
    private val analysisDao = object : AlarmDao by dao {
        override suspend fun putTrack(track: Track) = store.withTransaction {
            dao.track(track.uri)?.let { current -> dao.putTrack(track.copy(name = current.name)) }
            Unit
        }
    }
    override suspend fun submit(track: Track) = TrackAnalysis.submit(ctx, analysisDao, track)
    override suspend fun rename(uri: String, name: String) = dao.renameTrack(uri, name)
    override suspend fun cancel(uri: String) = TrackAnalysis.cancel(uri)
    override suspend fun discardClip(uri: String) = ScheduleCoordinator.serial {
        check(Prefs.clipFileForUri(ctx, uri) != null)
        check(LibraryDeletion(ctx).confirm(uri, remove = true, shown = emptySet()) == null)
    }
    override suspend fun library() = dao.libraryRequests()
    override suspend fun request(track: Track, restart: Boolean): Unit = store.withTransaction {
        dao.requestLibrary(LibraryAnalysis(track.uri))
        if (restart) dao.putTrack(track.copy(status = TrackStatus.QUEUED, detail = ""))
    }
    override suspend fun clearLibrary(uri: String) = dao.clearLibrary(uri)
    override suspend fun pending() = dao.pendingRingtones()
    override suspend fun resolve(id: Long, requestId: String, success: Boolean) {
        if (success) alarms.completeRingtone(id, requestId) else alarms.cancelRingtone(id, requestId)
    }
    override suspend fun save(alarm: Alarm, edit: RingtoneEdit) = alarms.saveAlarm(alarm, edit)
    override suspend fun delete(id: Long) = alarms.deleteAlarm(id)
}

internal enum class DraftAnalysisState { ANALYZING, READY, FAILED }
internal data class DraftAnalysis(val uri: String, val state: DraftAnalysisState)
internal data class DefaultRequest(
    val id: String, val uri: String, val background: Boolean = false,
    val state: DraftAnalysisState = DraftAnalysisState.ANALYZING
)

internal class RingtoneAnalysisCoordinator(private val storage: AnalysisStorage) {
    companion object {
        private var instance: RingtoneAnalysisCoordinator? = null
        @Synchronized fun get(ctx: Context) = instance ?: RingtoneAnalysisCoordinator(RoomAnalysisStorage(ctx.applicationContext))
            .also { instance = it }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val drafts = MutableStateFlow<Map<String, DraftAnalysis>>(emptyMap())
    val draftStates = drafts.asStateFlow()
    private val jobs = mutableMapOf<String, Job>()
    private val default = MutableStateFlow<DefaultRequest?>(null)
    val defaultRequest = default.asStateFlow()
    private var restored = false

    private suspend fun <T> command(block: suspend () -> T): T = mutex.withLock {
        withContext(Dispatchers.IO + NonCancellable) {
            if (!restored) {
                restore()
                restored = true
            }
            for ((uri, job) in jobs.toMap()) {
                if (job.isCompleted) finish(uri, job)
            }
            block()
        }
    }

    suspend fun recover() = command { Unit }

    private suspend fun restore() {
        storage.clean()
        default.value = storage.pendingDefault()
        val owners = storage.library() + storage.pending().map { it.targetUri } + listOfNotNull(default.value?.uri)
        for (track in storage.tracks()) {
            if (track.uri !in owners && TrackStatus.isBusy(track.status))
                storage.reset(track)
        }
        for (uri in owners.distinct()) {
            if (TrackStatus.isFailed(storage.track(uri)?.status.orEmpty())) resolve(uri, false) else ensureJob(uri)
        }
    }

    private suspend fun ensureJob(uri: String) {
        if (uri in jobs) return
        val track = storage.track(uri)
        if (track == null || storage.ready(track)) {
            resolve(uri, track != null)
            return
        }
        if (TrackStatus.isFailed(track.status)) storage.reset(track)
        val job = storage.submit(track)
        jobs[uri] = job
        scope.launch {
            job.join()
            mutex.withLock { finish(uri, job) }
        }
    }

    private suspend fun finish(uri: String, job: Job) {
        if (jobs[uri] !== job) return
        resolve(uri, TrackStatus.isReady(storage.track(uri)?.status.orEmpty()))
        jobs.remove(uri)
    }

    private suspend fun resolve(uri: String, success: Boolean) {
        default.value?.takeIf { it.uri == uri && it.state == DraftAnalysisState.ANALYZING }?.let {
            if (it.background && success) {
                setDefault(uri, null)
            } else {
                setDefault(null, it.copy(state = if (success) DraftAnalysisState.READY else DraftAnalysisState.FAILED))
            }
        }
        drafts.value = drafts.value.mapValues { (_, draft) ->
            if (draft.uri == uri && draft.state == DraftAnalysisState.ANALYZING)
                draft.copy(state = if (success) DraftAnalysisState.READY else DraftAnalysisState.FAILED)
            else draft
        }
        for (request in storage.pending().filter { it.targetUri == uri }) {
            storage.resolve(request.alarmId, request.requestId, success)
        }
        storage.clearLibrary(uri)
    }

    private suspend fun stopUnused() {
        val owners = drafts.value.values.filter { it.state == DraftAnalysisState.ANALYZING }.map { it.uri } +
            storage.library() + storage.pending().map { it.targetUri } +
            listOfNotNull(default.value?.takeIf { it.state == DraftAnalysisState.ANALYZING }?.uri)
        for (uri in jobs.keys - owners.toSet()) {
            jobs.remove(uri)
            storage.cancel(uri)
        }
    }

    private fun setDefault(selected: String?, request: DefaultRequest?) {
        storage.writeDefault(selected, request?.takeIf { it.background && it.state == DraftAnalysisState.ANALYZING })
        default.value = request
    }

    suspend fun selectDefault(uri: String): Boolean = command {
        if (uri.isNotBlank()) {
            val track = storage.track(uri)
            if (track != null && !storage.ready(track)) return@command false
        }
        setDefault(uri, null)
        stopUnused()
        true
    }

    suspend fun startDefault(uri: String, retryId: String? = null) = command {
        if (retryId != null && default.value?.id != retryId) return@command
        setDefault(null, DefaultRequest(java.util.UUID.randomUUID().toString(), uri))
        stopUnused()
        ensureJob(uri)
    }

    suspend fun cancelDefault(id: String) = command {
        if (default.value?.id == id) {
            setDefault(null, null)
            stopUnused()
        }
    }

    suspend fun confirmDefault(id: String) = command {
        val request = default.value ?: return@command
        if (request.id == id && request.state == DraftAnalysisState.READY) setDefault(request.uri, null)
    }

    suspend fun backgroundDefault(id: String) = command {
        val request = default.value ?: return@command
        if (request.id != id) return@command
        when (request.state) {
            DraftAnalysisState.READY -> setDefault(request.uri, null)
            DraftAnalysisState.ANALYZING -> setDefault(null, request.copy(background = true))
            DraftAnalysisState.FAILED -> Unit
        }
    }

    suspend fun startLibrary(uri: String, replace: Boolean = false) = command {
        if (BuiltinRingtones.isBuiltinUri(uri)) return@command
        val track = storage.track(uri) ?: return@command
        storage.request(track, uri !in jobs && (replace || TrackStatus.isFailed(track.status)))
        ensureJob(uri)
    }

    suspend fun cancelLibrary(uri: String) = command {
        storage.clearLibrary(uri)
        stopUnused()
    }

    suspend fun discardNewClip(uri: String) = command {
        val track = storage.track(uri) ?: return@command
        if (!track.isClip || TrackStatus.isReady(track.status)) return@command
        if (uri in jobs) {
            storage.cancel(uri)
            val job = jobs.getValue(uri)
            finish(uri, job)
        }
        if (TrackStatus.isReady(storage.track(uri)?.status.orEmpty())) return@command
        if (default.value?.uri == uri) setDefault(null, null)
        drafts.value = drafts.value.filterValues { it.uri != uri }
        resolve(uri, false)
        storage.discardClip(uri)
    }

    suspend fun renameTrack(uri: String, name: String) = command {
        if (BuiltinRingtones.isBuiltinUri(uri)) return@command
        val trimmed = name.trim()
        require(trimmed.isNotEmpty())
        if (storage.track(uri) != null) storage.rename(uri, trimmed)
    }

    suspend fun registerDraft(requestId: String, uri: String) = command {
        drafts.value[requestId]?.let {
            require(it.uri == uri)
            return@command
        }
        drafts.value += requestId to DraftAnalysis(uri, DraftAnalysisState.ANALYZING)
        ensureJob(uri)
    }

    suspend fun discardDraft(requestId: String) = command {
        drafts.value -= requestId
        stopUnused()
    }

    suspend fun save(alarm: Alarm, edit: RingtoneEdit, draftId: String? = null): Boolean = command {
        val background = edit as? RingtoneEdit.Background
        if (background != null) {
            val draft = requireNotNull(drafts.value[background.requestId])
            require(draft.uri == background.targetUri)
            val track = storage.track(background.targetUri)
            if (track == null || draft.state == DraftAnalysisState.FAILED || TrackStatus.isFailed(track.status)) {
                val previous = background.previousUri
                val fallback = previous.takeIf {
                    resolveAlarmSoundType(it) != AlarmSoundType.CUSTOM_AUDIO || storage.track(it) != null
                }.orEmpty()
                val result = storage.save(alarm.copy(ringUri = fallback), RingtoneEdit.Select)
                drafts.value -= background.requestId
                stopUnused()
                return@command result
            }
        }
        val result = storage.save(alarm, edit)
        (background?.requestId ?: draftId)?.let { drafts.value -= it }
        // Publication can finish on either side of the Room save transaction.
        if (background != null) ensureJob(background.targetUri)
        stopUnused()
        result
    }

    suspend fun cancelSaved(alarmId: Long, requestId: String) = command {
        storage.resolve(alarmId, requestId, false)
        stopUnused()
    }

    suspend fun deleteAlarm(alarmId: Long) = command {
        storage.delete(alarmId)
        stopUnused()
    }

    suspend fun <T : Any> deleteLibrary(uri: String, operation: suspend () -> T?): T? = command {
        TrackAnalysis.exclusive {
            operation().also { refreshed ->
                if (refreshed == null) {
                    if (default.value?.uri == uri) setDefault(null, null)
                    jobs.remove(uri)?.cancel()
                    drafts.value = drafts.value.mapValues { (_, draft) ->
                        if (draft.uri == uri) draft.copy(state = DraftAnalysisState.FAILED) else draft
                    }
                }
            }
        }
    }

    suspend fun <T> removeTrack(uri: String, remove: suspend () -> T): T = command {
        if (default.value?.uri == uri) setDefault(null, null)
        drafts.value = drafts.value.mapValues { (_, draft) ->
            if (draft.uri == uri) draft.copy(state = DraftAnalysisState.FAILED) else draft
        }
        resolve(uri, false)
        stopUnused()
        remove()
    }
}
