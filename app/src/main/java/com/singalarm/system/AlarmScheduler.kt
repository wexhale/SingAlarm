package com.singalarm.system

import android.app.*
import android.content.*
import android.net.Uri
import android.util.Log
import java.util.Base64
import java.util.logging.Logger
import com.singalarm.data.*
import java.io.*
import java.time.*
import kotlinx.coroutines.*

internal fun Context.index() = createDeviceProtectedStorageContext().getSharedPreferences("alarm_index", 0)
internal fun Alarm.pack(): String {
    val bytes = ByteArrayOutputStream()
    ObjectOutputStream(bytes).use { it.writeObject(this) }
    return Base64.getEncoder().encodeToString(bytes.toByteArray())
}
internal fun String.unpack(): Alarm? = runCatching {
    require(length <= 87384)
    ScheduleIndexCodec.decodeLegacyAlarm(Base64.getDecoder().decode(this))
}.getOrNull()

internal fun ScheduleRecord.alarm() = Alarm(
    id = alarmId, hour = hour, minute = minute, enabled = enabled, repeat = repeat,
    weekdays = weekdays, interval = interval, anchorDay = anchorDay, skipAt = skipAt,
    label = label, ringUri = ringUri, vibration = vibration, singing = singing,
    targetSeconds = targetSeconds, durationSeconds = durationSeconds, snoozeSeconds = snoozeSeconds,
    snoozeCount = snoozeCount, revision = revision
)

internal fun plan(alarm: Alarm, old: ScheduleRecord?, now: Long, zone: ZoneId): ScheduleRecord {
    if (old != null && old.revision > alarm.revision) return old
    val date = if (alarm.skipAt == 0L) null else {
        old?.takeIf { it.skipAt == alarm.skipAt || it.revision == alarm.revision }?.let { previous ->
            previous.skipLocalDate?.let(LocalDate::parse) ?: previous.skipZoneId?.let {
                Instant.ofEpochMilli(previous.skipAt).atZone(ZoneId.of(it)).toLocalDate()
            }
        }
            ?: Instant.ofEpochMilli(alarm.skipAt).atZone(zone).toLocalDate()
    }
    val skip = date?.let {
        val local = it.atTime(alarm.hour, alarm.minute)
        val transition = zone.rules.getTransition(local)
        if (transition?.isGap == true) transition.instant.toEpochMilli()
        else local.atZone(zone).toInstant().toEpochMilli()
    } ?: 0L
    val current = alarm.copy(skipAt = skip)
    val consumed = old?.consumedRevision
    val at = if (current.enabled && !(AlarmRepeat.isOnce(current.repeat) && consumed == current.revision))
        AlarmScheduler.nextInZone(current, now, zone, date?.toString()) else null
    val nap = old?.napTriggerAtMillis?.takeIf { !alarm.pendingPermission && it > now }
    return ScheduleRecord.fromAlarm(current, at, nap, if (nap != null) requireNotNull(old).napCount else 0,
        consumed, date?.toString(), date?.let { zone.id })
}

internal fun clearNap(row: ScheduleRecord): ScheduleRecord =
    row.copy(napTriggerAtMillis = null, napCount = 0)

internal fun ScheduleRecord.matchesTrigger(nap: Boolean, at: Long, requestedRevision: Long): Boolean =
    revision == requestedRevision && at == (if (nap) napTriggerAtMillis else nextTriggerAtMillis)

internal fun migrateLegacyIndex(values: Map<String, *>): List<ScheduleRecord> {
    val migrated = values.mapNotNull { (key, value) ->
        val id = key.removePrefix("alarm").toLongOrNull()
        if (!key.startsWith("alarm") || id == null) return@mapNotNull null
        runCatching {
            val a = requireNotNull((value as? String)?.unpack())
            require(a.id == id)
            val zone = ZoneId.systemDefault()
            val date = a.skipAt.takeUnless { it == 0L }?.let {
                Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString()
            }
            ScheduleRecord.fromAlarm(a, ((values["next$id"] ?: 0L) as Long).takeIf { it > 0 },
                ((values["nap$id"] ?: 0L) as Long).takeIf { it > 0 }, (values["count$id"] ?: 0) as Int,
                ((values["consumed$id"] ?: -1L) as Long).takeIf { it >= 0 }, date, date?.let { zone.id })
        }.onFailure { Logger.getLogger("AlarmScheduler").warning("Invalid legacy alarm $id") }.getOrNull()
    }
    val encoded = ScheduleIndexCodec.encodeSchedule(migrated)
    return ScheduleIndexCodec.decodeSchedule(encoded)
}

internal fun ScheduleRecord.consumeTrigger(nap: Boolean, next: Long?, armNext: (Long) -> Boolean,
                                          markRevoked: () -> Unit): ScheduleRecord {
    if (nap) return copy(napTriggerAtMillis = null)
    val scheduled = next?.takeIf(armNext)
    if (next != null && scheduled == null) markRevoked()
    return copy(nextTriggerAtMillis = scheduled,
        consumedRevision = if (AlarmRepeat.isOnce(repeat)) revision else consumedRevision)
}

object AlarmScheduler {
    @Synchronized internal fun hasNap(c: Context, id: Long) =
        records(c)[id]?.napTriggerAtMillis != null

    internal fun invalid(c: Context, alarm: Alarm) =
        c.index().getLong("invalid:${alarm.id}", -1) >= alarm.revision

    @Synchronized internal fun invalidate(c: Context, id: Long, revision: Long) {
        val row = records(c)[id]
        if (row == null || row.revision <= revision) {
            cancelIntent(c, id, false)
            cancelIntent(c, id, true)
            SnoozeNotification.cancel(c, id)
            row?.let { write(c, it.copy(nextTriggerAtMillis = null, napTriggerAtMillis = null, napCount = 0)) }
        }
        val active = c.index().getString("activeRing", null)
        RingQueue(c.index()).edit { rows ->
            rows.removeAll { it.cancelledByDeletion(id, revision, active) }
        }
    }
    private const val FIRE = "com.singalarm.FIRE"
    fun next(alarm: Alarm, after: Long = System.currentTimeMillis()) =
        nextInZone(alarm, after, ZoneId.systemDefault())

    internal fun nextInZone(a: Alarm, after: Long, zone: ZoneId, date: String? = null) =
        OccurrenceCalculator(a.hour, a.minute, a.repeat, a.weekdays, a.interval, a.anchorDay,
            zone, a.skipAt, date).next(after)

    private fun records(c: Context): MutableMap<Long, ScheduleRecord> {
        val prefs = c.index()
        val json = prefs.getString(ScheduleIndexCodec.SCHEDULE_KEY, null)
        val rows = if (json != null) ScheduleIndexCodec.decodeSchedule(json) else {
            val valid = migrateLegacyIndex(prefs.all)
            check(prefs.edit().putString(ScheduleIndexCodec.SCHEDULE_KEY,
                ScheduleIndexCodec.encodeSchedule(valid)).commit())
            valid
        }
        return rows.associateByTo(linkedMapOf()) { it.alarmId }
    }

    private fun write(c: Context, row: ScheduleRecord) {
        val rows = records(c)
        rows[row.alarmId] = row
        check(c.index().edit().putString(ScheduleIndexCodec.SCHEDULE_KEY,
            ScheduleIndexCodec.encodeSchedule(rows.values.toList()))
            .putString("alarm${row.alarmId}", row.alarm().pack()).commit())
    }
    private fun pending(c: Context, a: Long, snooze: Boolean, at: Long, rev: Long, count: Int): PendingIntent {
        val intent = Intent(c, AlarmReceiver::class.java).setAction(FIRE)
            .setData(Uri.parse("singalarm://fire/$a/$snooze"))
            .putExtra("id", a).putExtra("at", at).putExtra("rev", rev)
            .putExtra("count", count).putExtra("snooze", snooze)
        return PendingIntent.getBroadcast(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun cancelIntent(c: Context, id: Long, nap: Boolean) {
        val intent = Intent(c, AlarmReceiver::class.java).setAction(FIRE).setData(Uri.parse("singalarm://fire/$id/$nap"))
        val existing = PendingIntent.getBroadcast(c, 0, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        c.getSystemService(AlarmManager::class.java).cancel(existing)
        existing.cancel()
    }

    @Synchronized fun cancelRegular(c: Context, id: Long) {
        records(c)[id]?.let { write(c, it.copy(nextTriggerAtMillis = null)) }
        cancelIntent(c, id, false)
    }

    @Synchronized internal fun removeRecord(c: Context, id: Long, deleting: Boolean) {
        val rows = records(c)
        rows.remove(id)
        val prefs = c.index()
        val edit = prefs.edit().putString(ScheduleIndexCodec.SCHEDULE_KEY,
            ScheduleIndexCodec.encodeSchedule(rows.values.toList()))
        if (deleting) edit.putBoolean("deleting:$id", true)
        for (prefix in listOf("alarm", "next", "nap", "count", "consumed")) edit.remove("$prefix$id")
        prefs.getString(ScheduleIndexCodec.QUEUE_KEY, null)?.let { json ->
            val kept = ScheduleIndexCodec.decodeQueue(json).filterNot { it.alarmSnapshot.id == id }
            edit.putString(ScheduleIndexCodec.QUEUE_KEY, ScheduleIndexCodec.encodeQueue(kept))
        }
        prefs.all.keys.filter { it.startsWith("ring:") && it.endsWith(":$id") }.forEach { key ->
            for (prefix in listOf("", "end", "progress", "tries")) edit.remove("$prefix$key")
        }
        check(edit.commit())
    }

    @Synchronized internal fun cancelSnooze(c: Context, id: Long): Boolean {
        cancelIntent(c, id, true)
        SnoozeNotification.cancel(c, id)
        val row = records(c)[id] ?: return false
        if (row.napTriggerAtMillis == null && row.napCount == 0) return false
        write(c, clearNap(row))
        return true
    }

    @Synchronized fun cancelAll(c: Context, id: Long) {
        removeRecord(c, id, false)
        cancelIntent(c, id, false)
        cancelIntent(c, id, true)
        SnoozeNotification.cancel(c, id)
    }
    fun cancel(c: Context, id: Long) = cancelAll(c, id)

    @Synchronized fun sync(c: Context, alarm: Alarm): Boolean {
        if (invalid(c, alarm)) return true
        if (c.index().contains("deleting:${alarm.id}")) return false
        if (alarm.pendingPermission) {
            cancelAll(c, alarm.id)
            return true
        }
        val old = records(c)[alarm.id]
        if (!AlarmAccess.read(c).canRestore(alarm, old?.napTriggerAtMillis != null)) return false
        if (old != null && old.revision > alarm.revision) return false
        val row = plan(alarm, old, System.currentTimeMillis(), ZoneId.systemDefault())
        write(c, row)
        val regular = row.nextTriggerAtMillis?.let { arm(c, row, it, false, 0) }
            ?: run { cancelIntent(c, alarm.id, false); true }
        val nap = row.napTriggerAtMillis?.let { arm(c, row, it, true, row.napCount) }
            ?: run { SnoozeNotification.cancel(c, alarm.id); true }
        return regular && nap
    }

    private fun revoke(c: Context, alarm: Alarm) {
        check(c.index().edit().putLong("revoked:${alarm.id}", alarm.revision).commit())
        cancelAll(c, alarm.id)
        c.sendBroadcast(Intent(c, AlarmReceiver::class.java).setAction("com.singalarm.RECONCILE"))
    }

    @Synchronized internal fun mayRing(c: Context, alarm: Alarm): Boolean =
        !invalid(c, alarm) && records(c)[alarm.id]?.revision == alarm.revision

    @Synchronized internal fun schedule(c: Context, a: Alarm, at: Long, s: Boolean, count: Int): Boolean {
        val row = records(c)[a.id] ?: return false
        if (invalid(c, a) || a.revision != row.revision) return false
        if (!arm(c, row, at, s, count)) {
            revoke(c, a)
            return false
        }
        write(c, if (s) row.copy(napTriggerAtMillis = at, napCount = count) else row.copy(nextTriggerAtMillis = at))
        return true
    }

    private fun arm(c: Context, row: ScheduleRecord, at: Long, nap: Boolean, count: Int): Boolean {
        val manager = c.getSystemService(AlarmManager::class.java)
        val missing = AlarmAccess.read(c).missing(row.singing)
        if (missing.isNotEmpty()) {
            DiagnosticLog.record(
                c, DiagnosticLevel.WARN, "scheduler", "arm_blocked_permission",
                mapOf("id" to row.alarmId, "nap" to nap, "singing" to row.singing, "missing" to missing.joinToString(","))
            )
            return false
        }
        val home = c.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        val show = PendingIntent.getActivity(c, 0, home, PendingIntent.FLAG_IMMUTABLE)
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show),
                pending(c, row.alarmId, nap, at, row.revision, count))
            DiagnosticLog.record(
                c, DiagnosticLevel.INFO, "scheduler", "arm_ok",
                mapOf("id" to row.alarmId, "nap" to nap, "at" to at, "rev" to row.revision, "count" to count)
            )
            true
        } catch (e: SecurityException) {
            DiagnosticLog.recordError(
                c, "scheduler", "arm_security_exception", e,
                mapOf("id" to row.alarmId, "nap" to nap, "at" to at)
            )
            false
        }
    }

    suspend fun reconcile(c: Context) = ScheduleCoordinator.serial {
        LibraryDeletion(c).apply { replay(); cleanup() }
        val unlocked = StorageEnvironment.isUserUnlockedSafe(c)
        val repository = AlarmRepository(c)
        c.index().all.keys.filter { it.startsWith("deleting:") }.forEach {
            repository.finishDelete(it.substringAfter(':').toLong(), unlocked)
        }
        val cached = synchronized(this) { records(c) }
        val dao = if (unlocked) Store.get(c).dao() else null
        if (dao != null) Prefs.mirrorSettings(c)
        val alarms = dao?.alarms() ?: cached.values.map { it.alarm() }
        if (dao != null) (cached.keys - alarms.map { it.id }.toSet()).forEach { cancelAll(c, it) }
        val queued = c.index().getString(ScheduleIndexCodec.QUEUE_KEY, null)
            ?.let(ScheduleIndexCodec::decodeQueue).orEmpty()
        for (alarm in alarms) {
            // finishSession requests reconciliation after the queued occurrence is consumed.
            val revokedKey = "revoked:${alarm.id}"
            if (queued.any { it.alarmSnapshot.id == alarm.id && it.alarmSnapshot.revision == alarm.revision } &&
                (c.index().getLong(revokedKey, -1) == alarm.revision ||
                    AlarmAccess.read(c).missing(alarm.singing).isNotEmpty())) continue
            if (dao != null && c.index().contains(revokedKey)) {
                if (c.index().getLong(revokedKey, -1) == alarm.revision) {
                    dao.putAlarm(alarm.copy(enabled = false, pendingPermission = true, revision = alarm.revision + 1))
                    cancelAll(c, alarm.id)
                    check(c.index().edit().remove(revokedKey).commit())
                    continue
                }
                check(c.index().edit().remove(revokedKey).commit())
            }
            val old = cached[alarm.id]
            if (old != null && old.revision > alarm.revision) continue
            val planned = plan(alarm, old, System.currentTimeMillis(), ZoneId.systemDefault())
            val consumed = AlarmRepeat.isOnce(alarm.repeat) && planned.consumedRevision == alarm.revision
            val current = alarm.copy(enabled = alarm.enabled && !consumed, skipAt = planned.skipAt)
            if (current != alarm) dao?.putAlarm(current)
            if (unlocked) repository.synchronize(current) else if (!sync(c, current)) {
                check(c.index().edit().putLong("revoked:${alarm.id}", alarm.revision).commit())
                cancelAll(c, alarm.id)
            }
        }
    }

    @Synchronized internal fun fire(c: Context, i: Intent): Alarm? {
        val row = records(c)[i.getLongExtra("id", -1)] ?: return null
        val nap = i.getBooleanExtra("snooze", false)
        val at = i.getLongExtra("at", -1)
        if (!row.matchesTrigger(nap, at, i.getLongExtra("rev", -1))) return null
        val a = row.alarm()
        if (invalid(c, a)) return null

        val next = if (!nap && !AlarmRepeat.isOnce(a.repeat)) next(a, maxOf(at, System.currentTimeMillis())) else null
        val updated = row.consumeTrigger(nap, next, { arm(c, row, it, false, 0) }) {
            check(c.index().edit().putLong("revoked:${a.id}", a.revision).commit())
        }
        if (nap) SnoozeNotification.cancel(c, a.id)
        write(c, updated)
        return a
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        DiagnosticLog.installCrashHandler(c)
        val token = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (i.action) {
                    "com.singalarm.FIRE" -> ScheduleCoordinator.serial {
                        val scheduledAt = i.getLongExtra("at", 0L)
                        val delayMs = if (scheduledAt > 0L) System.currentTimeMillis() - scheduledAt else -1L
                        val alarmId = i.getLongExtra("id", -1L)
                        val nap = i.getBooleanExtra("snooze", false)
                        DiagnosticLog.record(
                            c, DiagnosticLevel.INFO, "receiver", "fire_received",
                            mapOf("id" to alarmId, "nap" to nap, "scheduledAt" to scheduledAt, "delayMs" to delayMs)
                        )
                        val a = AlarmScheduler.fire(c, i) ?: run {
                            DiagnosticLog.record(
                                c, DiagnosticLevel.WARN, "receiver", "fire_ignored",
                                mapOf("id" to alarmId, "nap" to nap, "scheduledAt" to scheduledAt)
                            )
                            return@serial
                        }
                        RingQueue(c.index()).edit {
                            it.add(queueRecord(a, scheduledAt, i.getIntExtra("count", 0).coerceAtLeast(0)))
                        }
                        val ring = Intent(c, RingService::class.java)
                        try {
                            c.startForegroundService(ring)
                            DiagnosticLog.record(
                                c, DiagnosticLevel.INFO, "receiver", "start_fgs_ok",
                                mapOf("id" to a.id, "singing" to a.singing, "delayMs" to delayMs)
                            )
                        } catch (e: RuntimeException) {
                            Log.w("AlarmReceiver", "系统限制启动响铃服务", e)
                            DiagnosticLog.recordError(
                                c, "receiver", "start_fgs_blocked", e,
                                mapOf("id" to a.id, "singing" to a.singing, "delayMs" to delayMs)
                            )
                            notifyBlockedRing(AppLanguage.wrapContext(c), a)
                        }
                        if (AlarmRepeat.isOnce(a.repeat) && StorageEnvironment.isUserUnlockedSafe(c)) {
                            val dao = Store.get(c).dao()
                            val stored = dao.alarm(a.id)
                            if (stored?.revision == a.revision && stored.enabled) dao.putAlarm(stored.copy(enabled = false))
                        }
                    }
                    ACTION_CANCEL_SNOOZE -> ScheduleCoordinator.serial {
                        val id = i.getLongExtra("id", -1L)
                        DiagnosticLog.record(c, DiagnosticLevel.INFO, "receiver", "cancel_snooze", mapOf("id" to id))
                        if (id >= 0L) AlarmScheduler.cancelSnooze(c, id)
                    }
                    else -> {
                        DiagnosticLog.record(
                            c, DiagnosticLevel.INFO, "receiver", "broadcast_reconcile",
                            mapOf("action" to i.action.orEmpty())
                        )
                        AlarmScheduler.reconcile(c)
                    }
                }
            } finally { token.finish() }
        }
    }
}
