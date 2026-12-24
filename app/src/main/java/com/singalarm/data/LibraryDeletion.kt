package com.singalarm.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import com.singalarm.system.AlarmScheduler
import com.singalarm.system.RingSessionBus
import com.singalarm.system.index
import org.json.JSONObject
import java.util.UUID
import java.io.File

internal fun deleteLibraryFile(file: File) {
    for (part in listOf(File(file.parentFile, file.name + ".tmp"), file)) {
        check(part.delete() || !part.exists())
    }
}

internal fun releaseLibraryMedia(uri: String, activeMedia: String?, hasTrack: Boolean,
                                clip: File?, releaseGrant: () -> Unit): Boolean {
    if (activeMedia == uri) return false
    if (!hasTrack) {
        if (clip != null) {
            deleteLibraryFile(clip)
        } else if (uri.startsWith("content://")) {
            releaseGrant()
        }
    }
    return true
}

internal fun Alarm.afterLibraryDeletion(uri: String, remove: Boolean): Alarm? {
    if (ringUri != uri || (!singing && !remove)) return null
    return copy(ringUri = if (remove) "" else uri, enabled = enabled && !singing,
        pendingPermission = pendingPermission && !singing, revision = revision + 1)
}

internal suspend fun replayLibraryDeletion(
    unlocked: Boolean, updateRows: suspend () -> Unit, cancelAppointments: () -> Unit,
    synchronize: suspend () -> Unit, clearIntent: () -> Unit
) {
    if (unlocked) updateRows()
    cancelAppointments()
    if (unlocked) {
        synchronize()
        clearIntent()
    }
}

internal class LibrarySongUnavailable : IllegalStateException()

internal data class DeletionImpact(val alarm: Alarm, val willClose: Boolean, val cancelNap: Boolean)

internal fun Alarm.deletionImpact(hasNap: Boolean, ringing: Boolean): DeletionImpact? {
    val willClose = enabled || pendingPermission
    return if (singing && (willClose || hasNap || ringing)) DeletionImpact(this, willClose, hasNap) else null
}

internal class LibraryDeletion(private val ctx: Context) {
    private val prefs get() = ctx.index()
    private val store get() = Store.get(ctx)
    private val dao get() = store.dao()

    suspend fun affected(uri: String): List<DeletionImpact> {
        val alarms = dao.alarms()
        val active = RingSessionBus.activeSession.value?.takeIf { it.singing && it.ringUri == uri && !it.isCompleted }
        return alarms.filter { it.ringUri == uri && it.singing }
            .sortedWith(compareBy(Alarm::hour, Alarm::minute, Alarm::id))
            .mapNotNull { it.deletionImpact(AlarmScheduler.hasNap(ctx, it.id), active?.alarmId == it.id) }
    }

    // Caller owns ScheduleCoordinator. A single outstanding journal entry serializes recovery.
    suspend fun confirm(uri: String, remove: Boolean, shown: Set<Long>): List<DeletionImpact>? {
        if (BuiltinRingtones.isBuiltinUri(uri)) return emptyList()
        replay()
        val affected = affected(uri)
        if (affected.any { it.alarm.id !in shown }) return affected
        val rows = dao.alarms().filter { it.afterLibraryDeletion(uri, remove) != null }
        val versions = JSONObject()
        val edit = prefs.edit()
        for (row in rows) {
            versions.put(row.id.toString(), row.revision)
            if (row.singing) edit.putLong("invalid:${row.id}", row.revision)
        }
        val op = JSONObject().put("id", UUID.randomUUID().toString()).put("uri", uri)
            .put("remove", remove).put("versions", versions)
        synchronized(AlarmScheduler) { check(edit.putString("libraryDeletion", op.toString()).commit()) }
        replay()
        return null
    }

    suspend fun replay() {
        val raw = prefs.getString("libraryDeletion", null) ?: return
        val op = JSONObject(raw)
        val uri = op.getString("uri")
        val remove = op.getBoolean("remove")
        val versions = op.getJSONObject("versions")
        val ids = versions.keys().asSequence().map(String::toLong).toList()
        suspend fun updateRows() = store.withTransaction {
            for (id in ids) {
                val old = dao.alarm(id) ?: continue
                if (old.revision != versions.getLong(id.toString())) continue
                old.afterLibraryDeletion(uri, remove)?.let {
                    dao.putAlarm(it)
                    dao.markSync(ScheduleSync(id, it.revision))
                }
            }
            dao.pendingRingtones().filter { it.targetUri == uri || it.previousUri == uri }
                .forEach { dao.clearPending(it.alarmId) }
            dao.clearLibrary(uri)
            if (remove) dao.deleteTrack(uri)
            else dao.track(uri)?.let { dao.putTrack(it.copy(status = TrackStatus.UNANALYZED, detail = "")) }
        }
        replayLibraryDeletion(StorageEnvironment.isUserUnlockedSafe(ctx), { updateRows() }, {
            for (id in ids) {
                val revision = versions.getLong(id.toString())
                if (prefs.getLong("invalid:$id", -1) == revision) AlarmScheduler.invalidate(ctx, id, revision)
            }
        }, {
            for (id in ids) dao.alarm(id)?.takeIf { it.revision == versions.getLong(id.toString()) + 1 }
                ?.let { AlarmRepository(ctx).synchronize(it) }
            deleteLibraryFile(Prefs.template(ctx, uri))
            val settings = Prefs.shared(ctx)
            if (settings.getString("ringUri", "") == uri) check(settings.edit().putString("ringUri", "").commit())
            if (remove) {
                check(prefs.edit().putBoolean("release:$uri", true).commit())
            }
            cleanup()
        }, { check(prefs.edit().remove("libraryDeletion").commit()) })
    }

    suspend fun cleanup() {
        if (!StorageEnvironment.isUserUnlockedSafe(ctx)) return
        synchronized(AlarmScheduler) {
            val active = prefs.getString("activeRing", null)?.let { com.singalarm.system.sessionTemplate(ctx, it) }
            ctx.filesDir.listFiles { file -> file.name.startsWith("session-") && file.extension == "sat" }
                ?.filter { it != active }?.forEach { check(it.delete() || !it.exists()) }
        }
        for (key in prefs.all.keys.filter { it.startsWith("release:") }) {
            val uri = key.removePrefix("release:")
            val released = releaseLibraryMedia(uri, prefs.getString("activeMedia", null),
                dao.track(uri) != null, Prefs.clipFileForUri(ctx, uri)) {
                try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: SecurityException) { /* Already released or imported without a grant. */ }
            }
            if (released) check(prefs.edit().remove(key).commit())
        }
    }
}
