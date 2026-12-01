package com.singalarm.data

const val SILENT_RING_URI = "singalarm://silent"
const val SYSTEM_DEFAULT_RING_LABEL = "系统闹钟铃声"
const val SILENT_RING_LABEL = "静音（仅震动）"

enum class AlarmSoundType { SYSTEM_DEFAULT, CUSTOM_AUDIO, SILENT }

fun resolveAlarmSoundType(ringUri: String): AlarmSoundType = when {
    ringUri.isBlank() -> AlarmSoundType.SYSTEM_DEFAULT
    ringUri == SILENT_RING_URI -> AlarmSoundType.SILENT
    else -> AlarmSoundType.CUSTOM_AUDIO
}

val Alarm.soundType: AlarmSoundType get() = resolveAlarmSoundType(ringUri)

fun Alarm.normalizeForRinging(): Alarm =
    if (singing && soundType == AlarmSoundType.SILENT) copy(singing = false) else this

fun ringtoneDisplayName(ringUri: String, tracks: List<Track>): String = when (resolveAlarmSoundType(ringUri)) {
    AlarmSoundType.SYSTEM_DEFAULT -> SYSTEM_DEFAULT_RING_LABEL
    AlarmSoundType.SILENT -> SILENT_RING_LABEL
    AlarmSoundType.CUSTOM_AUDIO -> tracks.find { it.uri == ringUri }?.name ?: "自定义铃声"
}

/** 铃声时长口径：读得到时显示 mm:ss，读不到才显示 —:—。 */
fun formatDuration(durationMs: Long): String =
    if (durationMs > 0) "%02d:%02d".format(durationMs / 60000, durationMs / 1000 % 60) else "—:—"
