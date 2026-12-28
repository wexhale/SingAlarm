package com.singalarm.system

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DiagnosticSnapshotData(
    val deviceLines: List<String>,
    val permissionLines: List<String>,
    val exitReasonLines: List<String>
)

internal object DiagnosticSnapshot {
    private val exitTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX").withZone(ZoneId.systemDefault())

    private val romPropKeys = listOf(
        "ro.miui.ui.version.name",
        "ro.mi.os.version.name",
        "ro.build.version.magic",
        "ro.build.version.emui",
        "ro.build.version.opporom",
        "ro.build.version.oplusrom",
        "ro.vivo.os.version",
        "ro.vivo.os.build.display.id",
        "ro.build.version.oneui",
        "ro.product.mod_device"
    )

    fun collect(context: Context): DiagnosticSnapshotData = DiagnosticSnapshotData(
        deviceLines = collectDeviceLines(context),
        permissionLines = collectPermissionLines(context),
        exitReasonLines = collectExitReasons(context)
    )

    private fun readSystemProperty(key: String): String = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String).orEmpty().trim()
    }.getOrDefault("")

    private fun collectDeviceLines(context: Context): List<String> = buildList {
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "unknown"
        val versionCode = pkgInfo?.longVersionCode ?: -1L
        val family = OemCompatibility.detectFamily(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())
        add("App: ${context.packageName} $versionName ($versionCode)")
        add("OemFamily: $family")
        add("Manufacturer: ${Build.MANUFACTURER}")
        add("Brand: ${Build.BRAND}")
        add("Model: ${Build.MODEL}")
        add("Device: ${Build.DEVICE} / Product: ${Build.PRODUCT}")
        add("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        add("Display: ${Build.DISPLAY}")
        add("Fingerprint: ${Build.FINGERPRINT}")
        val romProps = romPropKeys.mapNotNull { key ->
            val value = readSystemProperty(key)
            if (value.isNotEmpty()) "$key=$value" else null
        }
        if (romProps.isNotEmpty()) {
            add("ROMProps: ${romProps.joinToString(", ")}")
        }
    }

    private fun collectPermissionLines(context: Context): List<String> = buildList {
        val states = runCatching { AlarmAccess.states(context) }.getOrNull()
        if (states != null) {
            add("notifications: ${states.notifications}")
            add("ringChannelState: ${states.channel}")
            add("fullScreenIntent: ${states.fullScreen}")
            add("exactAlarm: ${states.exact}")
            add("microphone: ${states.microphone}")
            add("ignoringBatteryOptimizations: ${states.battery}")
        }

        val nm = runCatching { context.getSystemService(NotificationManager::class.java) }.getOrNull()
        if (nm != null) {
            add("areNotificationsEnabled: ${runCatching { nm.areNotificationsEnabled() }.getOrNull()}")
            if (Build.VERSION.SDK_INT >= 34) {
                add("canUseFullScreenIntent: ${runCatching { nm.canUseFullScreenIntent() }.getOrNull()}")
            }
            add("interruptionFilter(DND): ${interruptionFilterName(runCatching { nm.currentInterruptionFilter }.getOrDefault(-1))}")
            val ch = runCatching { nm.getNotificationChannel(RING_CHANNEL_ID) }.getOrNull()
            if (ch == null) {
                add("ringChannelDetail: missing")
            } else {
                add(
                    "ringChannelDetail: importance=${ch.importance}, " +
                        "canBypassDnd=${ch.canBypassDnd()}, " +
                        "lockscreenVisibility=${ch.lockscreenVisibility}, " +
                        "lights=${ch.shouldShowLights()}"
                )
            }
        }

        val am = runCatching { context.getSystemService(ActivityManager::class.java) }.getOrNull()
        if (am != null) {
            add("isBackgroundRestricted: ${runCatching { am.isBackgroundRestricted }.getOrNull()}")
        }

        val pm = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
        if (pm != null) {
            add("isPowerSaveMode: ${runCatching { pm.isPowerSaveMode }.getOrNull()}")
            add("isDeviceIdleMode: ${runCatching { pm.isDeviceIdleMode }.getOrNull()}")
            add("isInteractive: ${runCatching { pm.isInteractive }.getOrNull()}")
        }

        val km = runCatching { context.getSystemService(KeyguardManager::class.java) }.getOrNull()
        if (km != null) {
            add("isKeyguardLocked: ${runCatching { km.isKeyguardLocked }.getOrNull()}")
            add("isDeviceLocked: ${runCatching { km.isDeviceLocked }.getOrNull()}")
        }

        val audio = runCatching { context.getSystemService(AudioManager::class.java) }.getOrNull()
        if (audio != null) {
            val vol = runCatching { audio.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull()
            val maxVol = runCatching { audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) }.getOrNull()
            add("alarmVolume: $vol/$maxVol, ringerMode=${ringerModeName(runCatching { audio.ringerMode }.getOrDefault(-1))}")
        }

        val usage = runCatching { context.getSystemService(UsageStatsManager::class.java) }.getOrNull()
        if (usage != null) {
            add("appStandbyBucket: ${standbyBucketName(runCatching { usage.appStandbyBucket }.getOrDefault(-1))}")
        }

        val alarmMgr = runCatching { context.getSystemService(AlarmManager::class.java) }.getOrNull()
        if (alarmMgr != null) {
            val next = runCatching { alarmMgr.nextAlarmClock?.triggerTime }.getOrNull()
            val formatted = next?.let { exitTimeFormatter.format(Instant.ofEpochMilli(it)) } ?: "none"
            add("nextAlarmClock: $formatted")
        }
    }

    private fun collectExitReasons(context: Context): List<String> = runCatching {
        val am = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        am.getHistoricalProcessExitReasons(context.packageName, 0, 10).map { info ->
            val ts = exitTimeFormatter.format(Instant.ofEpochMilli(info.timestamp))
            val reason = exitReasonName(info.reason)
            val pssMb = info.pss / 1024L
            val rssMb = info.rss / 1024L
            val desc = DiagnosticSanitizer.sanitizeValue(info.description.orEmpty(), 120)
            "$ts reason=$reason status=${info.status} importance=${info.importance} pss=${pssMb}MB rss=${rssMb}MB" +
                if (desc.isNotEmpty()) " desc=\"$desc\"" else ""
        }
    }.getOrDefault(emptyList())

    private fun interruptionFilterName(filter: Int): String = when (filter) {
        NotificationManager.INTERRUPTION_FILTER_ALL -> "ALL"
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "PRIORITY"
        NotificationManager.INTERRUPTION_FILTER_NONE -> "NONE"
        NotificationManager.INTERRUPTION_FILTER_ALARMS -> "ALARMS"
        else -> "UNKNOWN($filter)"
    }

    private fun ringerModeName(mode: Int): String = when (mode) {
        AudioManager.RINGER_MODE_SILENT -> "SILENT"
        AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
        AudioManager.RINGER_MODE_NORMAL -> "NORMAL"
        else -> "UNKNOWN($mode)"
    }

    private fun standbyBucketName(bucket: Int): String = when (bucket) {
        UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "ACTIVE(10)"
        UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "WORKING_SET(20)"
        UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "FREQUENT(30)"
        UsageStatsManager.STANDBY_BUCKET_RARE -> "RARE(40)"
        UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "RESTRICTED(45)"
        else -> "BUCKET($bucket)"
    }

    private fun exitReasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        else -> "REASON($reason)"
    }
}
