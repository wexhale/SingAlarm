package com.singalarm.audio

import kotlin.math.*

data class MatchFrame(val totalMs: Long, val unlocked: Boolean, val status: String, val dbfs: Double?, val userHz: Double?)

class SingingMatcher(private val template: MelodyTemplate, private val targetMs: Long, private val minDbfs: Double, private val tolerance: Double = 0.10) {
    private var total = 0L
    private var processed = 0L
    private data class Interval(val start: Long, val end: Long, var credited: Long = 0)
    private val recent = ArrayDeque<Interval>()
    private var lastPlayback = -1L

    private fun confirm(start: Long, end: Long): Long {
        // Sub-window targets preserve the matcher's existing per-frame timing contract.
        if (targetMs < 240) return end - start
        val cutoff = end - 480
        while (recent.isNotEmpty() && recent.first().end <= cutoff) recent.removeFirst()
        recent.addLast(Interval(start, end))
        if (recent.sumOf { it.end - max(it.start, cutoff) } < 240L) return 0
        var added = 0L
        for (part in recent) {
            added += part.end - maxOf(part.start, cutoff, part.credited)
            part.credited = part.end
        }
        return added
    }

    private fun cancelEcho(input: DoubleArray, ref: ShortArray, offset: Int): DoubleArray {
        val taps = 8
        val gram = Array(taps) { DoubleArray(taps) }
        val rhs = DoubleArray(taps)
        val history = DoubleArray(input.size + taps - 1) {
            ref[(offset + it - taps / 2).coerceIn(ref.indices)] / 32768.0
        }
        for (i in input.indices) for (j in rhs.indices) {
            rhs[j] += history[i+j] * input[i]
            for (k in 0..j) gram[j][k] += history[i+j] * history[i+k]
        }
        val ridge = rhs.indices.sumOf { gram[it][it] } * .001 / taps + 1e-12
        // Solve the regularized normal equations using Cholesky factorization.
        for (j in rhs.indices) {
            gram[j][j] += ridge
            for (k in 0..j) {
                var value = gram[j][k]
                for (h in 0 until k) value -= gram[j][h] * gram[k][h]
                gram[j][k] = if (j == k) sqrt(value) else value / gram[k][k]
            }
            for (k in 0 until j) rhs[j] -= gram[j][k] * rhs[k]
            rhs[j] /= gram[j][j]
        }
        for (j in rhs.indices.reversed()) {
            for (k in j+1 until taps) rhs[j] -= gram[k][j] * rhs[k]
            rhs[j] /= gram[j][j]
        }
        return DoubleArray(input.size) { i -> input[i] - rhs.indices.sumOf { rhs[it] * history[i+it] } }
    }

    init { require(targetMs > 0 && minDbfs in -120.0..0.0) }

    fun process(pcm: ShortArray, sampleRate: Int, recordingStartMs: Long, playbackStartMs: Long, paused: Boolean = false): MatchFrame {
        require(sampleRate >= 8000 && recordingStartMs >= 0)
        val end = recordingStartMs + pcm.size * 1000L / sampleRate
        val fresh = (end - max(processed, recordingStartMs)).coerceAtLeast(0)
        if (paused || recordingStartMs > processed || (fresh > 0 && lastPlayback >= 0 &&
                abs(playbackStartMs - lastPlayback) > fresh + 100)) recent.clear()
        if (fresh > 0) lastPlayback = playbackStartMs
        processed = max(processed, end)
        fun idle(status: String) = MatchFrame(total, false, status, null, null)
        if (paused || fresh == 0L || total == targetMs) return idle("跟唱暂停")
        val n = (pcm.size.toLong() * 8000 / sampleRate).toInt()
        if (n !in 240..640 || playbackStartMs < 0) return idle("等待播放对齐")
        val input = DoubleArray(n) { pcm[(it.toLong()*sampleRate/8000).toInt()] / 32768.0 }
        val energy = input.sumOf { it * it }
        if (energy < n * 1e-7) return idle("等待人声")
        val ref = template.reference
        val predicted = (playbackStartMs * 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        var best = 0.0
        var offset = -1
        fun compare(start: Int, stride: Int) {
            var dot = 0.0
            var norm = 0.0
            var mic = 0.0
            for (i in input.indices step stride) {
                val r = ref[start+i] / 32768.0
                dot += r * input[i]
                norm += r * r
                mic += input[i] * input[i]
            }
            val score = abs(dot) / sqrt(max(1e-16, norm * mic))
            if (score > best) { best = score; offset = start }
        }
        val low = max(0, predicted - 4800)
        val high = min(ref.size - n, predicted.coerceAtMost(Int.MAX_VALUE - 320) + 320)
        for (start in low..high step 4) compare(start, 4)
        if (offset < 0) return idle("等待播放对齐")
        val coarse = offset
        best = 0.0
        for (start in max(low, coarse-4)..min(high, coarse+4)) compare(start, 1)
        if (best < .30) return idle("等待播放对齐")
        val residual = cancelEcho(input, ref, offset)
        val power = residual.sumOf { it * it } / n
        val db = if (power > 0) 10 * log10(power) else null
        val hz = pitch(residual)
        val target = template.pitches.getOrNull((offset + n/2) / MelodyTemplate.FRAME) ?: 0f
        val matches = hz != null && target > 0 && hz / target in (1 - tolerance)..(1 + tolerance)
        val status = when {
            db == null || db < minDbfs -> "声音较轻，请提高音量"
            hz == null -> "未检测到稳定人声"
            !matches -> "旋律未匹配，请跟随原曲旋律"
            else -> "旋律匹配 · 有效跟唱"
        }
        val valid = matches && db != null && db >= minDbfs
        val credit = if (valid) confirm(end - fresh, end) else 0L
        if (valid && credit == 0L) return MatchFrame(total, false, "正在确认跟唱", db, hz)
        total = min(targetMs, total + credit)
        return MatchFrame(total, valid && total == targetMs, status, db, hz)
    }
}
