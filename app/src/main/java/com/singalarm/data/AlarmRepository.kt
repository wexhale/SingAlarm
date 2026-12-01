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

    suspend fun saveAlarm(alarm: Alarm): Boolean = ScheduleCoordinator.serial {
        val dao = store.dao()
        val saved = store.withTransaction {
            val previous = if (alarm.id == 0L) null else requireNotNull(dao.alarm(alarm.id))
            val current = alarm.copy(
                pendingPermission = !alarm.enabled && alarm.pendingPermission,
                revision = (previous?.revision ?: 0L) + 1L
            )
            current.copy(id = dao.putAlarm(current))
        }
        synchronize(saved)
    }

    internal suspend fun synchronize(alarm: Alarm): Boolean {
        if (AlarmScheduler.sync(context, alarm)) return true
        val pending = alarm.copy(enabled = false, pendingPermission = true, revision = alarm.revision + 1)
        store.dao().putAlarm(pending)
        AlarmScheduler.cancelAll(context, alarm.id)
        return false
    }

    suspend fun updateAllVibration(enabled: Boolean) = ScheduleCoordinator.serial {
        val dao = store.dao()
        val rows = store.withTransaction {
            dao.updateAllVibration(enabled)
            dao.alarms()
        }
        rows.forEach { synchronize(it) }
    }

    suspend fun renameOrDeleteLabel(oldLabel: String, newLabel: String?) = ScheduleCoordinator.serial {
        val dao = store.dao()
        val rows = store.withTransaction {
            val changed = dao.withLabel(oldLabel)
            dao.renameLabel(oldLabel, newLabel.orEmpty())
            changed.map { it.copy(label = newLabel.orEmpty(), revision = it.revision + 1) }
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
                    store.dao().deleteAlarm(id)
                    check(context.index().edit().remove("deleting:$id").commit())
                }
            }
        )
    }
}

internal suspend fun completeDeletion(dequeue: suspend () -> Unit, cancel: () -> Unit, delete: suspend () -> Unit) {
    dequeue()
    cancel()
    delete()
}

class SaveAlarmUseCase(private val repository: AlarmRepository) {
    suspend operator fun invoke(alarm: Alarm) = repository.saveAlarm(alarm)
}
