package com.singalarm.system

import com.singalarm.data.Alarm
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager

internal data class AlarmAccess(val notifications: Boolean, val exact: Boolean, val microphone: Boolean,
                               val fullScreenIntent: Boolean = true) {
    fun recommendedMissing(): List<String> = if (fullScreenIntent) emptyList() else listOf("全屏响铃")

    fun missing(singing: Boolean) = buildList {
        if (!notifications) add("通知")
        if (!exact) add("精确闹钟")
        if (singing && !microphone) add("麦克风")
    }

    fun canRestore(alarm: Alarm, hasSnooze: Boolean): Boolean =
        !alarm.pendingPermission && ((!alarm.enabled && !hasSnooze) || missing(alarm.singing).isEmpty())

    companion object {
        fun read(context: Context): AlarmAccess {
            val manager = context.getSystemService(NotificationManager::class.java)
            return AlarmAccess(
                manager.areNotificationsEnabled() && manager.getNotificationChannel("ring")?.importance != NotificationManager.IMPORTANCE_NONE,
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                android.os.Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()
            )
        }
    }
}
