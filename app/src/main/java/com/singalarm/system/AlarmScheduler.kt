package com.singalarm.system

import android.app.*
import android.content.*
import android.net.Uri
import android.os.UserManager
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
    val at = if (current.enabled && !(current.repeat == "仅一次" && consumed == current.revision))
        AlarmScheduler.nextInZone(current, now, zone, date?.toString()) else null
    val nap = old?.napTriggerAtMillis?.takeIf { it > now }
    return ScheduleRecord.fromAlarm(current, at, nap, if (nap != null) requireNotNull(old).napCount else 0,
        consumed, date?.toString(), date?.let { zone.id })
}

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

object AlarmScheduler {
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
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, id, nap, 0, 0, 0))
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

    @Synchronized fun cancelAll(c: Context, id: Long) {
        removeRecord(c, id, false)
        cancelIntent(c, id, false)
        cancelIntent(c, id, true)
    }
    fun cancel(c: Context, id: Long) = cancelAll(c, id)

    @Synchronized fun sync(c: Context, alarm: Alarm): Boolean {
        if (c.index().contains("deleting:${alarm.id}")) return false
        val old = records(c)[alarm.id]
        if (old != null && old.revision > alarm.revision) return false
        val row = plan(alarm, old, System.currentTimeMillis(), ZoneId.systemDefault())
        write(c, row)
        val regular = row.nextTriggerAtMillis?.let { arm(c, row, it, false, 0) }
            ?: run { cancelIntent(c, alarm.id, false); true }
        val nap = row.napTriggerAtMillis?.let { arm(c, row, it, true, row.napCount) } ?: true
        return regular && nap
    }

    @Synchronized internal fun schedule(c: Context, a: Alarm, at: Long, s: Boolean, count: Int): Boolean {
        val row = records(c)[a.id] ?: return false
        if (a.revision != row.revision || !arm(c, row, at, s, count)) return false
        write(c, if (s) row.copy(napTriggerAtMillis = at, napCount = count) else row.copy(nextTriggerAtMillis = at))
        return true
    }

    private fun arm(c: Context, row: ScheduleRecord, at: Long, nap: Boolean, count: Int): Boolean {
        val manager = c.getSystemService(AlarmManager::class.java)
        if (!manager.canScheduleExactAlarms()) return false
        val home = c.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        val show = PendingIntent.getActivity(c, 0, home, PendingIntent.FLAG_IMMUTABLE)
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show),
                pending(c, row.alarmId, nap, at, row.revision, count))
            true
        } catch (_: SecurityException) { false }
    }

    suspend fun reconcile(c: Context) = ScheduleCoordinator.serial {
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
        for (alarm in alarms) {
            val old = cached[alarm.id]
            if (old != null && old.revision > alarm.revision) continue
            val planned = plan(alarm, old, System.currentTimeMillis(), ZoneId.systemDefault())
            val consumed = alarm.repeat == "仅一次" && planned.consumedRevision == alarm.revision
            val current = alarm.copy(enabled = alarm.enabled && !consumed, skipAt = planned.skipAt)
            if (current != alarm) dao?.putAlarm(current)
            sync(c, current)
        }
    }

    @Synchronized internal fun fire(c: Context, i: Intent): Alarm? {
        val row = records(c)[i.getLongExtra("id", -1)] ?: return null
        val nap = i.getBooleanExtra("snooze", false)
        val at = i.getLongExtra("at", -1)
        val expected = if (nap) row.napTriggerAtMillis else row.nextTriggerAtMillis
        if (row.revision != i.getLongExtra("rev", -1) || expected != at) return null
        val a = row.alarm()
        val next = if (!nap && a.repeat != "仅一次") next(a, maxOf(at, System.currentTimeMillis())) else null
        val updated = if (nap) row.copy(napTriggerAtMillis = null) else row.copy(
            nextTriggerAtMillis = next, consumedRevision = if (a.repeat == "仅一次") a.revision else row.consumedRevision)
        write(c, updated)
        next?.let { arm(c, updated, it, false, 0) }
        return a
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val token = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (i.action == "com.singalarm.FIRE") ScheduleCoordinator.serial {
                    val a = AlarmScheduler.fire(c,i) ?: return@serial
                    val ring = Intent(c,RingService::class.java).putExtra("alarm",a)
                        .putExtra("at",i.getLongExtra("at",0)).putExtra("count",i.getIntExtra("count",0))
                    c.startForegroundService(ring)
                    if(a.repeat == "仅一次" && c.getSystemService(UserManager::class.java).isUserUnlocked) {
                        val dao = Store.get(c).dao()
                        val stored = dao.alarm(a.id)
                        if(stored?.revision == a.revision && stored.enabled) dao.putAlarm(stored.copy(enabled=false))
                    }
                } else AlarmScheduler.reconcile(c)
            } finally { token.finish() }
        }
    }
}
