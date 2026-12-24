package com.singalarm.data

import android.content.Context
import com.singalarm.R

const val SILENT_RING_URI = "singalarm://silent"
const val SYSTEM_DEFAULT_RING_LABEL = "序拍"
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

fun Track.localizedName(context: Context): String {
    BuiltinRingtones.find(uri)?.let { return it.displayName(context) }
    if (PracticeTrack.isPracticeUri(uri) && (name == "跟唱练习曲" || name.isBlank())) {
        return context.getString(R.string.ringtone_practice_name)
    }
    return name
}

fun Track.localizedArtist(context: Context): String = when {
    BuiltinRingtones.isBuiltinUri(uri) -> BuiltinRingtones.artistLabel(context)
    artist.isBlank() || artist == BUILTIN_ARTIST_LABEL -> context.getString(R.string.ringtone_local_audio)
    else -> artist
}

fun ringtoneDisplayName(ringUri: String, tracks: List<Track>): String = when (resolveAlarmSoundType(ringUri)) {
    AlarmSoundType.SYSTEM_DEFAULT -> SYSTEM_DEFAULT_RING_LABEL
    AlarmSoundType.SILENT -> SILENT_RING_LABEL
    AlarmSoundType.CUSTOM_AUDIO -> BuiltinRingtones.find(ringUri)?.name
        ?: tracks.find { it.uri == ringUri }?.name
        ?: "自定义铃声"
}

fun ringtoneDisplayName(context: Context, ringUri: String, tracks: List<Track>): String = when (resolveAlarmSoundType(ringUri)) {
    AlarmSoundType.SYSTEM_DEFAULT -> BuiltinRingtones.default.displayName(context)
    AlarmSoundType.SILENT -> context.getString(R.string.ringtone_silent_label)
    AlarmSoundType.CUSTOM_AUDIO -> BuiltinRingtones.displayName(context, ringUri)
        ?: tracks.find { it.uri == ringUri }?.localizedName(context)
        ?: if (PracticeTrack.isPracticeUri(ringUri)) context.getString(R.string.ringtone_practice_name)
        else context.getString(R.string.ringtone_custom_fallback)
}

/** 铃声时长口径：读得到时显示 mm:ss，读不到才显示 —:—。 */
fun formatDuration(durationMs: Long): String =
    if (durationMs > 0) "%02d:%02d".format(durationMs / 60000, durationMs / 1000 % 60) else "—:—"

internal fun needsCustomSongTitleLookup(ringUri: String): Boolean =
    resolveAlarmSoundType(ringUri) == AlarmSoundType.CUSTOM_AUDIO &&
        !BuiltinRingtones.isBuiltinUri(ringUri) &&
        !PracticeTrack.isPracticeUri(ringUri)

internal fun selectRingSongTitle(libraryTitle: String?, metadataTitle: String?, fallback: String): String =
    libraryTitle?.trim()?.takeIf { it.isNotEmpty() }
        ?: metadataTitle?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallback

internal fun lockSongTitle(context: Context, uri: String, fallback: String): String {
    BuiltinRingtones.displayName(context, uri)?.let { return it }
    if (resolveAlarmSoundType(uri) != AlarmSoundType.CUSTOM_AUDIO) return ringtoneDisplayName(context, uri, emptyList())
    if (PracticeTrack.isPracticeUri(uri)) return context.getString(R.string.ringtone_practice_name)
    val source = android.net.Uri.parse(uri)
    val title = runCatching {
        val reader = android.media.MediaMetadataRetriever()
        try {
            reader.setDataSource(context, source)
            reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
        } finally { reader.release() }
    }.getOrNull()
    if (!title.isNullOrBlank()) return title
    return runCatching {
        context.contentResolver.query(source,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
}
