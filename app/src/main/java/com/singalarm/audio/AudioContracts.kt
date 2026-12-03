package com.singalarm.audio

/** 抽象麦克风采集源，隔离 Android AudioRecord 便于 L1 JVM 桩测试 */
interface AudioCaptureSource {
    fun start(): Boolean
    fun read(buffer: ShortArray, offset: Int, size: Int): Int // < 0 表示错误或已停止
    fun stop()
    fun release()
}

/** 无锁播放时钟：仅由播放控制线程写锚点，采集线程只读推算，严禁跨线程调用 MediaPlayer */
interface PlaybackClock {
    fun currentPositionMs(nowMonoNs: Long = System.nanoTime()): Long?
}

data class PlaybackAnchor(
    val anchorPosMs: Long,
    val anchorMonoNs: Long,
    val playing: Boolean,
    val durationMs: Long // <= 0 表示未知或非循环
)

interface MelodicCollector {
    fun appendPcm16Mono(samples: ShortArray, count: Int, sampleRateHz: Int)
    fun finish(): MelodyTemplate?
}

fun volumePercentToMinDbfs(percent: Int): Double {
    val p = percent.coerceIn(0, 100)
    return if (p <= 20) -50.0 + 0.6 * p else -38.0 + 0.35 * (p - 20)
}

fun pitchPercentToTolerance(percent: Int): Double = percent.coerceIn(1, 30) / 100.0

data class SingingInterval(val firstSample: Long, val endSample: Long)
data class SingingPhrase(val startMs: Int, val endMs: Int, val passed: Boolean)
data class SingingSlice(
    val generation: Long, val firstSample: Long, val endSample: Long,
    val clipMs: Double, val offsetMs: Double?, val playbackDbfs: Double?,
    val residualDbfs: Double?, val hz: Double?, val valid: Boolean,
    val phrases: List<SingingPhrase>, val intervals: List<SingingInterval>,
    val totalSamples: Long, val unlocked: Boolean
) {
    val totalMs: Long get() = totalSamples / 16
}
