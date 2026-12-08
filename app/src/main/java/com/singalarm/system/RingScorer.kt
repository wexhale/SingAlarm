package com.singalarm.system

import com.singalarm.audio.*

internal fun SingingSlice.feedback() = when {
    offsetMs == null -> "正在对齐铃声"
    intervals.isNotEmpty() -> "达标时长已累计"
    phrases.any { !it.passed } -> "跟随旋律再试一次"
    valid -> "正在匹配乐句"
    else -> "请唱得比铃声响一些"
}

internal class RingScorer(
    private val playback: PlaybackClock,
    ref: MelodyTemplate,
    settings: SingingSettings,
    remaining: Long,
    private val trial: TrialCapture? = null,
    private val alarmVolume: () -> Int = { -1 }
) {
    private val matcher = StreamingSingingMatcher(ref, settings.volume, settings.pitch, remaining)
    private val timeline = CaptureTimeline(ref.reference.size / 8L)
    private var previous: CaptureAnchor? = null
    private var previousSize = 0
    private var lastVolume = -1

    fun score(block: ShortArray, paused: Boolean): List<SingingSlice> {
        val n = block.size
        val readNs = System.nanoTime()
        val clip = playback.currentPositionMs(readNs - n * 1_000_000_000L / StreamingSingingMatcher.SAMPLE_RATE) ?: -1
        if (paused || clip < 0) {
            timeline.interrupt()
            previous = null
            return emptyList()
        }
        val vol = alarmVolume()
        if (lastVolume >= 0 && vol >= 0 && vol != lastVolume) {
            timeline.interrupt()
            previous = null
        }
        if (vol >= 0) lastVolume = vol
        val anchor = timeline.block(clip, n)
        val rows = ArrayList<SingingSlice>()
        if (anchor.endsPrevious) previous?.let {
            matcher.process(block, 0, 0, it.generation, it.firstSample + previousSize,
                it.clipMs + previousSize / 16.0, naturalEnd = true, emit = rows::add)
        }
        matcher.process(block, 0, n, anchor.generation, anchor.firstSample, anchor.clipMs, emit = rows::add)
        previous = anchor
        previousSize = n
        trial?.append(block, anchor, rows)
        return rows
    }
}
