package com.singalarm.system

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.annotation.StringRes
import com.singalarm.R
import com.singalarm.data.Alarm

enum class PermissionGrantState { GRANTED, DENIED, PERMANENTLY_DENIED, NOT_APPLICABLE, RESTRICTED, UNKNOWN }

internal enum class RequiredPermission(@StringRes val labelRes: Int) {
    NOTIFICATIONS(R.string.perm_notifications),
    EXACT_ALARM(R.string.perm_exact_alarm),
    MICROPHONE(R.string.perm_microphone),
    FULL_SCREEN(R.string.perm_full_screen)
}

internal data class AlarmPermissionStates(val notifications: PermissionGrantState, val channel: PermissionGrantState,
    val fullScreen: PermissionGrantState, val exact: PermissionGrantState, val microphone: PermissionGrantState,
    val battery: PermissionGrantState) {
    fun access() = AlarmAccess(notifications == PermissionGrantState.GRANTED && channel != PermissionGrantState.DENIED,
        exact == PermissionGrantState.GRANTED, microphone == PermissionGrantState.GRANTED,
        fullScreen in listOf(PermissionGrantState.GRANTED, PermissionGrantState.NOT_APPLICABLE))
}

internal data class AlarmAccess(val notifications: Boolean, val exact: Boolean, val microphone: Boolean,
                               val fullScreenIntent: Boolean = true) {
    fun recommendedMissing(): List<RequiredPermission> =
        if (fullScreenIntent) emptyList() else listOf(RequiredPermission.FULL_SCREEN)

    fun missing(singing: Boolean): List<RequiredPermission> = buildList {
        if (!notifications) add(RequiredPermission.NOTIFICATIONS)
        if (!exact) add(RequiredPermission.EXACT_ALARM)
        if (singing && !microphone) add(RequiredPermission.MICROPHONE)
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
