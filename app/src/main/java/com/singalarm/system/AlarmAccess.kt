package com.singalarm.system

import com.singalarm.data.Alarm
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

enum class PermissionGrantState { GRANTED, DENIED, PERMANENTLY_DENIED, NOT_APPLICABLE, RESTRICTED, UNKNOWN }

internal data class AlarmPermissionStates(val notifications: PermissionGrantState, val channel: PermissionGrantState,
    val fullScreen: PermissionGrantState, val exact: PermissionGrantState, val microphone: PermissionGrantState,
    val battery: PermissionGrantState) {
    fun access() = AlarmAccess(notifications == PermissionGrantState.GRANTED && channel != PermissionGrantState.DENIED,
        exact == PermissionGrantState.GRANTED, microphone == PermissionGrantState.GRANTED,
        fullScreen in listOf(PermissionGrantState.GRANTED, PermissionGrantState.NOT_APPLICABLE))
}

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
        fun read(context: Context): AlarmAccess = states(context).access()

        fun states(context: Context): AlarmPermissionStates {
            fun state(allowed: Boolean) = if (allowed) PermissionGrantState.GRANTED else PermissionGrantState.DENIED
            fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            val manager = context.getSystemService(NotificationManager::class.java)
            val sdk = Build.VERSION.SDK_INT
            return AlarmPermissionStates(
                state(manager.areNotificationsEnabled() && (sdk < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))),
                manager.getNotificationChannel(RING_CHANNEL_ID)?.let { state(it.importance != NotificationManager.IMPORTANCE_NONE) }
                    ?: PermissionGrantState.UNKNOWN,
                if (sdk >= 34) state(manager.canUseFullScreenIntent()) else PermissionGrantState.NOT_APPLICABLE,
                state(context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()),
                state(granted(Manifest.permission.RECORD_AUDIO)),
                state(context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName))
            )
        }
    }
}
