package com.singalarm.system

import android.app.*
import android.content.*
import android.net.Uri
import android.os.UserManager
import android.util.Base64
import com.singalarm.data.Alarm
import com.singalarm.data.Store
import java.io.*
import java.time.*
import kotlinx.coroutines.*

internal fun Context.index() = createDeviceProtectedStorageContext().getSharedPreferences("alarm_index", 0)
internal fun Alarm.pack(): String {
    val bytes = ByteArrayOutputStream()
    ObjectOutputStream(bytes).use { it.writeObject(this) }
    return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
}
internal fun String.unpack(): Alarm? = runCatching {
    ObjectInputStream(Base64.decode(this, Base64.NO_WRAP).inputStream()).use { it.readObject() as Alarm }
}.getOrNull()

object AlarmScheduler {
    private const val FIRE = "com.singalarm.FIRE"
    fun next(alarm: Alarm, after: Long = System.currentTimeMillis()): Long? {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        val interval = alarm.interval.coerceIn(1, 3660)
        for (offset in 0..maxOf(15, interval * 2 + 1)) {
            val date = today.plusDays(offset.toLong())
            val day = date.dayOfWeek.value
            val match = when (alarm.repeat) {
                "工作日" -> day <= 5
                "周末" -> day >= 6
                "自定义" -> alarm.weekdays and (1 shl (day - 1)) != 0
                "每隔N天" -> (date.toEpochDay() - alarm.anchorDay) % interval == 0L
                else -> true
            }
            if (!match) continue
            val at = date.atTime(alarm.hour, alarm.minute).atZone(zone).toInstant().toEpochMilli()
            if (at <= after) continue
            if (at != alarm.skipAt) return at
            if (alarm.repeat == "仅一次") return null
        }
        return null
    }
    private fun pending(c: Context, a: Long, snooze: Boolean, at: Long, rev: Long, count: Int): PendingIntent {
        val intent = Intent(c, AlarmReceiver::class.java).setAction(FIRE)
            .setData(Uri.parse("singalarm://fire/$a/$snooze"))
            .putExtra("id", a).putExtra("at", at).putExtra("rev", rev)
            .putExtra("count", count).putExtra("snooze", snooze)
        return PendingIntent.getBroadcast(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    @Synchronized fun cancel(c: Context, id: Long) {
        val manager = c.getSystemService(AlarmManager::class.java)
        for (s in listOf(false,true)) manager.cancel(pending(c,id,s,0,0,0))
        c.index().edit().remove("alarm$id").remove("next$id").remove("nap$id").remove("count$id").apply()
    }
    @Synchronized fun sync(c: Context, alarm: Alarm): Boolean {
        val old = c.index().getString("alarm${alarm.id}", null)?.unpack()
        if (old?.revision != alarm.revision) cancel(c,alarm.id)
        if (!alarm.enabled) { cancel(c, alarm.id); return true }
        val at = next(alarm)
        c.index().edit().putString("alarm${alarm.id}",alarm.pack()).apply()
        if (at == null) { c.index().edit().remove("next${alarm.id}").apply(); return true }
        return schedule(c,alarm,at,false,0)
    }
    @Synchronized internal fun schedule(c: Context,a: Alarm,at: Long,s: Boolean,count: Int): Boolean {
        val id = a.id
        val manager = c.getSystemService(AlarmManager::class.java)
        if (!manager.canScheduleExactAlarms()) return false
        val home = c.packageManager.getLaunchIntentForPackage(c.packageName) ?: return false
        val show = PendingIntent.getActivity(c,0,home,PendingIntent.FLAG_IMMUTABLE)
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at,show),pending(c,id,s,at,a.revision,count))
            c.index().edit().putLong(if(s) "nap$id" else "next$id",at).apply {
                if(s) putInt("count$id",count)
            }.apply()
            true
        }
        catch (_: SecurityException) { false }
    }
    suspend fun reconcile(c: Context) {
        withContext(Dispatchers.IO) {
            val index = c.index()
            val cached = index.all.filterKeys { it.startsWith("alarm") }.values.mapNotNull { (it as? String)?.unpack() }
            val unlocked = c.getSystemService(UserManager::class.java).isUserUnlocked
            val alarms = if (unlocked) Store.get(c).dao().alarms() else cached
            if (unlocked) cached.filter { old -> alarms.none { it.id == old.id } }.forEach { cancel(c,it.id) }
            for(a in alarms) {
                val consumed = index.getLong("consumed${a.id}",-1L) == a.revision
                if(consumed && a.repeat == "仅一次") {
                    if(unlocked && a.enabled) Store.get(c).dao().putAlarm(a.copy(enabled=false))
                } else sync(c,a)
                val nap = index.getLong("nap${a.id}",0)
                if(nap > System.currentTimeMillis()) schedule(c,a,nap,true,index.getInt("count${a.id}",1))
            }
        }
    }
    @Synchronized internal fun fire(c: Context,i: Intent): Alarm? {
        val id = i.getLongExtra("id",-1)
        val a = c.index().getString("alarm$id",null)?.unpack() ?: return null
        val s = i.getBooleanExtra("snooze",false)
        val key = if(s) "nap$id" else "next$id"
        val at = i.getLongExtra("at",-1)
        if (a.revision != i.getLongExtra("rev",-1) || c.index().getLong(key,0) != at) return null
        c.index().edit().remove(key).apply()
        if (!s && a.repeat != "仅一次") next(a,maxOf(at,System.currentTimeMillis()))?.let { schedule(c,a,it,false,0) }
        if (!s && a.repeat == "仅一次") c.index().edit().putLong("consumed$id",a.revision).apply()
        return a
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val token = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (i.action == "com.singalarm.FIRE") {
                    val a = AlarmScheduler.fire(c,i) ?: return@launch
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
