package com.singalarm.ui

import android.content.Context
import com.singalarm.data.Prefs
import kotlin.math.roundToInt

internal data class ScannedAudioCandidate(
    val uri: String,
    val title: String,
    val artist: String,
    val durationMs: Long
)

internal enum class ScanDurationPreset(val range: ScanDurationRange) {
    ALL(ScanDurationRange(0, null)),
    AT_LEAST_30S(ScanDurationRange(30, null)),
    ONE_TO_SIX_MIN(ScanDurationRange(60, 360)),
    THIRTY_SEC_TO_TEN_MIN(ScanDurationRange(30, 600))
}

internal data class ScanDurationRange(
    val minSec: Int,
    val maxSec: Int?
) {
    val canDecreaseMin: Boolean get() = minSec > MIN_SEC
    val canIncreaseMin: Boolean get() = minSec < (maxSec ?: MAX_FINITE_SEC)
    val canDecreaseMax: Boolean get() = maxSec == null || maxSec > minSec
    val canIncreaseMax: Boolean get() = maxSec != null

    fun normalize(): ScanDurationRange {
        val clampedMin = minSec.coerceIn(MIN_SEC, MAX_FINITE_SEC)
        val clampedMax = maxSec?.coerceIn(clampedMin, MAX_FINITE_SEC)
        return ScanDurationRange(clampedMin, clampedMax)
    }

    /** 按整秒闭区间匹配，与铃声库 formatDuration (durationMs / 1000) 展示口径一致。 */
    fun matches(durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val seconds = durationMs / 1000L
        return seconds >= minSec.toLong() && (maxSec == null || seconds <= maxSec.toLong())
    }

    fun adjustMin(delta: Int): ScanDurationRange {
        if (delta == 0) return this
        val upper = maxSec ?: MAX_FINITE_SEC
        return copy(minSec = (minSec + delta).coerceIn(MIN_SEC, upper))
    }

    fun adjustMax(delta: Int): ScanDurationRange {
        if (delta == 0) return this
        return if (maxSec == null) {
            if (delta < 0) {
                val next = (MAX_FINITE_SEC + 1 + delta).coerceIn(minSec, MAX_FINITE_SEC)
                copy(maxSec = next)
            } else {
                this
            }
        } else {
            val candidate = maxSec + delta
            if (candidate > MAX_FINITE_SEC) copy(maxSec = null)
            else copy(maxSec = candidate.coerceIn(minSec, MAX_FINITE_SEC))
        }
    }

    fun toSliderRange(): ClosedFloatingPointRange<Float> =
        minSec.toFloat()..(maxSec ?: SLIDER_UNLIMITED).toFloat()

    fun matchedPreset(): ScanDurationPreset? =
        ScanDurationPreset.entries.firstOrNull { it.range == this }

    companion object {
        const val MIN_SEC = 0
        const val MAX_FINITE_SEC = 600
        const val SLIDER_UNLIMITED = MAX_FINITE_SEC + 1
        val DEFAULT = ScanDurationRange(30, MAX_FINITE_SEC)

        fun fromSlider(start: Float, end: Float): ScanDurationRange {
            val rawStart = start.roundToInt().coerceIn(MIN_SEC, MAX_FINITE_SEC)
            val rawEnd = end.roundToInt().coerceIn(MIN_SEC, SLIDER_UNLIMITED)
            val max = if (rawEnd >= SLIDER_UNLIMITED) null else rawEnd.coerceAtLeast(rawStart)
            val min = if (max != null) rawStart.coerceAtMost(max) else rawStart
            return ScanDurationRange(min, max)
        }

        fun formatSeconds(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            return "%02d:%02d".format(safe / 60, safe % 60)
        }
    }
}

internal data class ScanDurationSummary(
    val matchedCount: Int,
    val newCount: Int,
    val skippedCount: Int
)

internal fun filterScanCandidates(
    candidates: List<ScannedAudioCandidate>,
    range: ScanDurationRange
): List<ScannedAudioCandidate> {
    val normalized = range.normalize()
    return candidates.filter { normalized.matches(it.durationMs) }
}

internal fun summarizeScanCandidates(
    candidates: List<ScannedAudioCandidate>,
    existingUris: Set<String>,
    range: ScanDurationRange
): ScanDurationSummary {
    val matched = filterScanCandidates(candidates, range)
    val seen = HashSet<String>(matched.size)
    var newCount = 0
    var skippedCount = 0
    for (item in matched) {
        if (item.uri in existingUris || !seen.add(item.uri)) skippedCount++
        else newCount++
    }
    return ScanDurationSummary(
        matchedCount = matched.size,
        newCount = newCount,
        skippedCount = skippedCount
    )
}

private const val KEY_SCAN_MIN_SEC = "scan_duration_min_sec"
private const val KEY_SCAN_MAX_SEC = "scan_duration_max_sec"
private const val UNLIMITED_STORED_VALUE = -1

internal fun loadSavedScanDurationRange(context: Context): ScanDurationRange {
    val prefs = Prefs.shared(context)
    if (!prefs.contains(KEY_SCAN_MIN_SEC) && !prefs.contains(KEY_SCAN_MAX_SEC)) {
        return ScanDurationRange.DEFAULT
    }
    val minSec = prefs.getInt(KEY_SCAN_MIN_SEC, ScanDurationRange.DEFAULT.minSec)
    val rawMax = prefs.getInt(KEY_SCAN_MAX_SEC, ScanDurationRange.DEFAULT.maxSec ?: UNLIMITED_STORED_VALUE)
    val maxSec = if (rawMax < 0) null else rawMax
    return ScanDurationRange(minSec, maxSec).normalize()
}

internal fun saveScanDurationRange(context: Context, range: ScanDurationRange) {
    val normalized = range.normalize()
    Prefs.shared(context).edit()
        .putInt(KEY_SCAN_MIN_SEC, normalized.minSec)
        .putInt(KEY_SCAN_MAX_SEC, normalized.maxSec ?: UNLIMITED_STORED_VALUE)
        .apply()
}
