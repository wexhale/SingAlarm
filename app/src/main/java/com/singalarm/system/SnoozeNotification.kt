package com.singalarm.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.singalarm.data.Alarm
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val SNOOZE_CHANNEL_ID = "snooze"
internal const val ACTION_CANCEL_SNOOZE = "com.singalarm.CANCEL_SNOOZE"

internal object SnoozeNotification {
    private val clockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    internal fun durationText(seconds: Int): String {
        val safe = seconds.coerceAtLeast(1)
        return if (safe % 60 == 0) "${safe / 60} 分钟" else "$safe 秒"
    }

    internal fun buttonText(seconds: Int): String = "${durationText(seconds)}后再响"

    internal fun notificationId(alarmId: Long): Int =
        100_000 + Math.floorMod(alarmId, 1_000_000L).toInt()

    internal fun title(alarm: Alarm): String = alarm.label.ifBlank { "跟唱闹钟" }

    internal fun contentText(
        seconds: Int,
        triggerAtMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val clock = Instant.ofEpochMilli(triggerAtMillis).atZone(zone).format(clockFormatter)
        return "${durationText(seconds)}后（$clock）再次响铃"
    }

    internal fun ensureChannel(nm: NotificationManager): NotificationChannel {
        nm.getNotificationChannel(SNOOZE_CHANNEL_ID)?.let { return it }
        nm.createNotificationChannel(
            NotificationChannel(SNOOZE_CHANNEL_ID, "再响提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        return nm.getNotificationChannel(SNOOZE_CHANNEL_ID)
    }

    internal fun show(context: Context, alarm: Alarm, triggerAtMillis: Long, snoozeSeconds: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        ensureChannel(nm)

        val id = notificationId(alarm.id)
        val openPending = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?.let {
                PendingIntent.getActivity(
                    context,
                    id,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

        val cancelIntent = Intent(context, AlarmReceiver::class.java)
            .setAction(ACTION_CANCEL_SNOOZE)
            .setData(Uri.parse("singalarm://cancel-snooze/${alarm.id}"))
            .putExtra("id", alarm.id)
        val cancelPending = PendingIntent.getBroadcast(
            context,
            0,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = Notification.Builder(context, SNOOZE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title(alarm))
            .setContentText(contentText(snoozeSeconds, triggerAtMillis))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(false)
            .setAutoCancel(true)
            .setWhen(triggerAtMillis)
            .setShowWhen(true)
            .addAction(Notification.Action.Builder(null, "取消再响", cancelPending).build())
        if (openPending != null) builder.setContentIntent(openPending)

        runCatching { nm.notify(id, builder.build()) }
    }

    internal fun cancel(context: Context, alarmId: Long) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(notificationId(alarmId)) }
    }
}
