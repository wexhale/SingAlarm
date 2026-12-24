package com.singalarm.data

import android.content.Context
import androidx.room.withTransaction
import com.singalarm.system.AlarmScheduler
import com.singalarm.system.RingService
import com.singalarm.system.index
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object ScheduleCoordinator {
    private val mutex = Mutex()
    internal suspend fun <T> serial(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { mutex.withLock { block() } }
}

class AlarmRepository(context: Context) {
    private val context = context.applicationContext
    private val store get() = Store.get(context)

    suspend fun saveAlarm(alarm: Alarm, ringtone: RingtoneEdit? = null): Boolean = ScheduleCoordinator.serial {
        val dao = store.dao()
        LibraryDeletion(context).replay()
        val saved = store.withTransaction {
            val previous = if (alarm.id == 0L) null else requireNotNull(dao.alarm(alarm.id))
            val edit = ringtone ?: if (previous?.ringUri == alarm.ringUri && previous.singing == alarm.singing)
                RingtoneEdit.Keep else RingtoneEdit.Select
            val background = edit as? RingtoneEdit.Background
            val ready = background != null && TrackStatus.isReady(dao.track(background.targetUri)?.status.orEmpty())
            val current = alarm.copy(
                ringUri = edit.effectiveUri(alarm, previous, ready, Prefs.shared(context).getString("ringUri", "").orEmpty()),
                pendingPermission = !alarm.enabled && alarm.pendingPermission,
                revision = (previous?.revision ?: 0L) + 1L
            )
            val invalidated = context.index().getLong("invalid:${alarm.id}", -1)
            val trackStatus = if (BuiltinRingtones.isBuiltinOrDefault(current.ringUri)) null
                else dao.track(current.ringUri)?.status
            if (shouldBlockInvalidatedSingingSave(alarm.revision, invalidated, current, trackStatus)) {
                throw LibrarySongUnavailable()
            }
            val id = dao.putAlarm(current)
            if (background != null && !ready) {
                dao.putPending(PendingRingtone(id, background.requestId, background.targetUri, background.previousUri))
            } else if (edit != RingtoneEdit.Keep) {
                dao.clearPending(id)
            }
            dao.markSync(ScheduleSync(id, current.revision))
            current.copy(id = id)
        }
        synchronize(saved)
    }

    suspend fun completeRingtone(id: Long, requestId: String) = resolveRingtone(id, requestId, true)

    suspend fun cancelRingtone(id: Long, requestId: String) = resolveRingtone(id, requestId, false)

    private suspend fun resolveRingtone(id: Long, requestId: String, completed: Boolean) = ScheduleCoordinator.serial {
        val dao = store.dao()
        val updated = store.withTransaction {
            val request = dao.pendingRingtone(id)?.takeIf { it.requestId == requestId } ?: return@withTransaction null
            val latest = dao.alarm(id) ?: return@withTransaction null
            val uri = if (completed) {
                if (!TrackStatus.isReady(dao.track(request.targetUri)?.status.orEmpty())) return@withTransaction null
                request.targetUri
            } else {
                request.previousUri.takeIf { resolveAlarmSoundType(it) != AlarmSoundType.CUSTOM_AUDIO || dao.track(it) != null }.orEmpty()
            }
            val row = latest.copy(ringUri = uri, revision = latest.revision + 1)
            dao.putAlarm(row)
            dao.clearPending(id)
            dao.markSync(ScheduleSync(id, row.revision))
            row
        }
        if (updated != null) synchronize(updated)
    }

    internal suspend fun synchronize(alarm: Alarm): Boolean {
        val dao = store.dao()
        if (AlarmScheduler.sync(context, alarm)) {
            dao.clearSynced(alarm.id, alarm.revision)
            return true
        }
        val pending = alarm.copy(enabled = false, pendingPermission = true, revision = alarm.revision + 1)
        store.withTransaction {
            dao.putAlarm(pending)
            dao.markSync(ScheduleSync(pending.id, pending.revision))
        }
        AlarmScheduler.cancelAll(context, alarm.id)
        return false
    }

    suspend fun updateAllVibration(enabled: Boolean) = ScheduleCoordinator.serial {
        val dao = store.dao()
        val rows = store.withTransaction {
            dao.updateAllVibration(enabled)
            dao.alarms().onEach { dao.markSync(ScheduleSync(it.id, it.revision)) }
        }
        rows.forEach { synchronize(it) }
    }

    suspend fun renameOrDeleteLabel(oldLabel: String, newLabel: String?) = ScheduleCoordinator.serial {
        val dao = store.dao()
        val rows = store.withTransaction {
            val changed = dao.withLabel(oldLabel)
            dao.renameLabel(oldLabel, newLabel.orEmpty())
            changed.map { it.copy(label = newLabel.orEmpty(), revision = it.revision + 1) }
                .onEach { dao.markSync(ScheduleSync(it.id, it.revision)) }
        }
        rows.forEach { synchronize(it) }
    }

    suspend fun deleteAlarm(id: Long) = ScheduleCoordinator.serial {
        finishDelete(id, StorageEnvironment.isUserUnlockedSafe(context))
    }

    internal suspend fun finishDelete(id: Long, unlocked: Boolean) {
        completeDeletion(
            dequeue = {
                AlarmScheduler.removeRecord(context, id, deleting = true)
                withContext(Dispatchers.Main.immediate) {
                    RingService.current?.let { service ->
                        if (service.sound?.alarm?.id == id) service.finishSession(service.session)
                    }
                }
            },
            cancel = { AlarmScheduler.cancelAll(context, id) },
            delete = {
                if (unlocked) {
                    store.withTransaction {
                        val dao = store.dao()
                        dao.clearPending(id)
                        dao.clearSynced(id, Long.MAX_VALUE)
                        dao.deleteAlarm(id)
                    }
                    check(context.index().edit().remove("deleting:$id").commit())
                }
            }
        )
    }
}

internal fun shouldBlockInvalidatedSingingSave(
    alarmRevision: Long,
    invalidatedRevision: Long,
    current: Alarm,
    trackStatus: String?
): Boolean {
    if (invalidatedRevision < 0) return false
    if (alarmRevision <= invalidatedRevision) return true
    if (!current.singing || (!current.enabled && !current.pendingPermission)) return false
    if (BuiltinRingtones.isBuiltinOrDefault(current.ringUri)) return false
    return !TrackStatus.isReady(trackStatus.orEmpty())
}

internal suspend fun completeDeletion(dequeue: suspend () -> Unit, cancel: () -> Unit, delete: suspend () -> Unit) {
    dequeue()
    cancel()
    delete()
}

class SaveAlarmUseCase(private val repository: AlarmRepository) {
    suspend operator fun invoke(alarm: Alarm) = repository.saveAlarm(alarm)
}
