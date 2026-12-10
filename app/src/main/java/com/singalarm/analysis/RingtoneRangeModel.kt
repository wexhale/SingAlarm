package com.singalarm.analysis

import com.singalarm.data.Track
import java.util.Locale

const val MIN_CLIP_MS = 5_000L
const val MAX_CLIP_MS = 900_000L
const val SHORT_AUDIO_MIN_MS = 500L

data class ClipRange(val startMs: Long, val endMs: Long, val lockedFull: Boolean)

/** A missing duration must be read from the source before opening the range editor. */
fun defaultClipRange(durationMs: Long): ClipRange? = if (durationMs <= 0) null else
    ClipRange(0, durationMs.coerceAtMost(MAX_CLIP_MS), durationMs < MIN_CLIP_MS)

fun clampStart(startMs: Long, endMs: Long, durationMs: Long): Long {
    if (durationMs < MIN_CLIP_MS) return 0
    val end = endMs.coerceIn(MIN_CLIP_MS, durationMs)
    return startMs.coerceIn(maxOf(0, end - MAX_CLIP_MS), end - MIN_CLIP_MS)
}

fun clampEnd(endMs: Long, startMs: Long, durationMs: Long): Long {
    if (durationMs < MIN_CLIP_MS) return durationMs.coerceAtLeast(0)
    val start = startMs.coerceIn(0, durationMs - MIN_CLIP_MS)
    return endMs.coerceIn(start + MIN_CLIP_MS, start + minOf(durationMs - start, MAX_CLIP_MS))
}

fun formatClipTimestamp(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    return if (minutes < 60) String.format(Locale.ROOT, "%02d:%02d", minutes, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", minutes / 60, minutes % 60, seconds % 60)
}

fun defaultClipName(baseName: String, startMs: Long, endMs: Long) =
    "${baseName}•${formatClipTimestamp(startMs)}-${formatClipTimestamp(endMs)}"

/** null follows the handles, empty text stays editable until confirmation. */
data class ClipName(val editedText: String? = null) {
    fun displayed(defaultName: String) = editedText ?: defaultName
    fun confirmed(defaultName: String) = editedText?.trim().orEmpty().ifEmpty { defaultName }
}

/** Pass the result of clipsForSource for the selected source. */
fun findDuplicateClip(existingClips: Iterable<Track>, startMs: Long, endMs: Long): Track? =
    existingClips.firstOrNull { it.isClip && it.clipStartMs / 1000 == startMs / 1000 &&
        it.clipEndMs / 1000 == endMs / 1000 }
