package com.singalarm.audio

import kotlin.math.*

/**
 * K03: construct once per session with the settings snapshot. Call process serially on the
 * capture thread with 16 kHz mono PCM16, a generation-relative sample index and the song
 * position at the first sample. Advance generation on pause/resume, loop, seek or restart.
 * Set naturalEnd only on the final read of a naturally completed track (an empty read is
 * supported). Consume totalMs for progress and unlocked as a one-shot event. An end-only
 * settlement can refer to the last complete slice. The template is borrowed and read-only.
 */
class StreamingSingingMatcher(
    private val reference: ShortArray, pitches: FloatArray, frameMs: Int,
    private val volume: Int, private val difficulty: Int, durationMs: Long
) {
    constructor(template: MelodyTemplate, volume: Int, difficulty: Int, durationMs: Long) :
        this(template.reference, template.pitches, 40, volume, difficulty, durationMs)

    companion object {
        const val PARAMETER_VERSION = "app-007-candidate-1"
        const val SAMPLE_RATE = 16000
        private const val SLICE = 160
        private const val SEARCH = 1600
        private const val LAG = 120
    }

    init {
        require(volume in 0..100 && difficulty in 0..100 && durationMs in 1..Long.MAX_VALUE / 16)
        require(reference.size in 1..MelodyTemplate.MAX_SAMPLES && frameMs in 1..2000)
        require(pitches.size.toLong() * frameMs <= reference.size / 8L)
    }
    private data class Note(val start: Int, var end: Int, val hz: Double, val group: Int)
    private val notes = ArrayList<Note>()
    private val groups = ArrayList<IntRange>()
    init {
        if (difficulty > 0) for ((i, value) in pitches.withIndex()) {
            if (value <= 0) continue
            val start = i * frameMs
            val end = start + frameMs
            val last = notes.lastOrNull()
            if (last == null || last.end != start || start - notes[groups.last().first].start >= 2000) {
                groups.add(notes.size..notes.size)
            } else if (abs(1200 * log2(value / last.hz)) <= 50) {
                last.end = end
                continue
            } else groups[groups.lastIndex] = groups.last().first..notes.size
            notes += Note(start, end, value.toDouble(), groups.lastIndex)
        }
    }

    private val cap = durationMs * 16
    var totalSamples = 0L
        private set
    private var generation = -1L
    private var next = 0L
    private var anchor = 0L
    private var clip = 0L
    private var ended = false
    private var filled = 0
    private val frame = ShortArray(SLICE)
    private val residual = DoubleArray(SLICE)
    private val pitchHistory = DoubleArray(4 * SLICE)
    private var historySize = 0
    private val path = DoubleArray(SEARCH * 2 + SLICE)
    private val powers = DoubleArray(10)
    private var powerIndex = 0
    private var powerCount = 0
    private var offset = 0
    private var gain = 0.0
    private var missed = 51
    private var nextGroup = 0
    private var lastNote = -1
    private var owner = -1
    private var previousHz: Double? = null
    private val matches = HashMap<Int, MutableList<Double>>()
    private val intervals = HashMap<Int, MutableList<SingingInterval>>()
    private val delays = HashMap<Int, Double>()
    private var lastSlice: SingingSlice? = null

    fun process(pcm: ShortArray, from: Int, count: Int, generation: Long, firstSample: Long,
                clipMs: Double, naturalEnd: Boolean = false, emit: (SingingSlice) -> Unit) {
        require(from >= 0 && count >= 0 && from <= pcm.size - count)
        require(generation >= 0 && firstSample in 0..Long.MAX_VALUE-count && clipMs.isFinite())
        if (generation < this.generation || generation == this.generation && ended) return
        val skip = if (generation == this.generation) (next - firstSample).coerceIn(0, count.toLong()).toInt() else 0
        if (count > 0 && skip == count) return
        val start = firstSample + skip
        val initial = (clipMs * 16).roundToLong() + skip
        if (generation != this.generation || start != next || abs(initial - (clip + (start-anchor))) > SEARCH) {
            this.generation = generation
            next = start
            anchor = start
            clip = initial
            filled = 0
            missed = 51
            offset = 0
            powerIndex = 0
            powerCount = 0
            powers.fill(0.0)
            matches.clear()
            intervals.clear()
            delays.clear()
            lastSlice = null
            owner = -1
            lastNote = -1
            previousHz = null
            historySize = 0
            ended = false
        }
        var cursor = from + skip
        val limit = from + count
        while (cursor < limit) {
            val n = min(SLICE - filled, limit - cursor)
            pcm.copyInto(frame, filled, cursor, cursor + n)
            filled += n
            cursor += n
            next += n
            if (filled == SLICE) {
                filled = 0
                val row = analyze(clip + (next - SLICE - anchor), naturalEnd && limit-cursor < SLICE)
                lastSlice = row
                emit(row)
            }
        }
        if (naturalEnd) {
            val row = lastSlice
            if (row != null) {
                val settlement = settle(row.copy(phrases = emptyList(), intervals = emptyList(), unlocked = false), true)
                if (settlement.phrases.isNotEmpty()) emit(settlement)
            }
            ended = true
        }
    }

    private fun analyze(initial: Long, naturalEnd: Boolean): SingingSlice {
        val length = reference.size * 2
        val left = (initial - SEARCH).coerceIn(0, length.toLong()).toInt()
        val right = (initial + SEARCH + SLICE).coerceIn(0, length.toLong()).toInt()
        for (i in left until right) {
            val a = reference[i / 2].toDouble()
            path[i-left] = if (i % 2 == 0) a else (a + reference[min(i/2+1, reference.lastIndex)]) * .5
        }
        val energy = frame.sumOf { it.toDouble() * it }
        val last = right-left-SLICE
        var best = .85 * .85
        var location = -1
        // Test the tracked path first. A near-perfect fit needs no reacquisition scan.
        fun probe(at: Int, power: Double) {
            if (power <= 0 || energy == 0.0) return
            var dot = 0.0
            for (i in frame.indices) dot += frame[i] * path[at+i]
            val score = dot * dot / (energy * power)
            if (score >= best && (score > best || location < 0 || at < location)) {
                best = score
                location = at
                gain = dot / power
            }
        }
        val tracked = initial + offset - left
        if (tracked in 0L..last.toLong()) {
            val at = tracked.toInt()
            probe(at, frame.indices.sumOf { path[at+it] * path[at+it] })
        }
        if (best < .999999 && last >= 0 && energy > 0) {
            var power = frame.indices.sumOf { path[it] * path[it] }
            for (at in 0..last) {
                probe(at, power)
                if (at < last) power += path[at+SLICE].pow(2) - path[at].pow(2)
            }
        }
        if (location >= 0) {
            offset = (left + location - initial).toInt()
            missed = 0
        } else missed = min(51, missed + 1)
        val at = initial + offset - left
        val trusted = missed <= 50 && at in 0L..last.toLong()
        var ring = 0.0
        var voice = 0.0
        for (i in frame.indices) {
            val prediction = if (trusted) path[at.toInt()+i] * gain else 0.0
            residual[i] = frame[i] - prediction
            ring += prediction * prediction
            voice += residual[i] * residual[i]
        }
        powers[powerIndex] = ring
        powerIndex = (powerIndex+1) % powers.size
        powerCount = min(powers.size, powerCount+1)
        fun db(sum: Double) = if (sum > 0 && trusted) 10 * log10(sum / SLICE / 32768.0.pow(2)) else null
        val playback = db(powers.sum() / powerCount)
        val level = db(voice)
        val valid = level != null && level > max(-60.0, playback ?: -60.0) + 1 + .11 * volume
        val time = (initial + offset) / 16.0
        val hz = if (difficulty > 0 && valid) {
            if (historySize == pitchHistory.size) {
                pitchHistory.copyInto(pitchHistory, 0, SLICE, historySize)
                historySize -= SLICE
            }
            residual.copyInto(pitchHistory, historySize)
            historySize += SLICE
            frequency(residual, SLICE) ?: if (historySize > SLICE) frequency(pitchHistory, historySize) else null
        } else {
            historySize = 0
            null
        }
        if (lastSlice == null) {
            nextGroup = groups.binarySearch { notes[it.first].start.compareTo(time) }.let { if (it < 0) -it-1 else it }
        }
        val row = SingingSlice(generation, next-SLICE, next, time, if (trusted) offset/16.0 else null,
            playback, level, hz, valid, emptyList(), emptyList(), totalSamples, false)
        if (difficulty == 0) return if (valid) credit(row, listOf(SingingInterval(next-SLICE,next))) else row
        assign(row)
        if (valid) collectVolume(row)
        return settle(row, naturalEnd)
    }

    private val periods = DoubleArray(pitchHistory.size / 2)
    private fun frequency(samples: DoubleArray, size: Int): Double? {
        var last = -1.0
        var count = 0
        for (i in 0 until size-1) if (samples[i] <= 0 && samples[i+1] > 0) {
            val cross = i - samples[i] / (samples[i+1]-samples[i])
            if (last >= 0) periods[count++] = cross-last
            last = cross
        }
        if (count == 0) return null
        java.util.Arrays.sort(periods, 0, count)
        val median = (periods[count/2] + periods[(count-1)/2]) / 2
        val hz = SAMPLE_RATE / median
        return hz.takeIf { it in 65.0..1600.0 && max(median-periods[0], periods[count-1]-median) < .18*median }
    }

    private fun assign(row: SingingSlice) {
        val hz = row.hz
        if (hz == null) {
            previousHz = null
            return
        }
        val prior = previousHz
        val onset = prior == null || abs(1200 * log2(hz/prior)) > 75
        if (onset) {
            owner = -1
            previousHz = hz
        }
        val found = notes.binarySearch { it.start.compareTo(row.clipMs) }
        val i = if (found >= 0) found else -found-2
        if (i > lastNote && notes[i].group >= nextGroup && row.clipMs-notes[i].start <= LAG) {
            val cents = abs(1200 * log2(hz/notes[i].hz))
            if (onset || min(cents, abs(cents-1200)) <= 50.000000001) {
                previousHz = hz
                lastNote = i
                owner = i
                val group = notes[i].group
                if (i == groups[group].last) delays[group] = row.clipMs - notes[i].start
            }
        }
        if (owner >= 0 && notes[owner].group >= nextGroup && row.clipMs < notes[owner].end + LAG) {
            matches.getOrPut(owner) { ArrayList() }.add(hz)
        }
    }

    private fun collectVolume(row: SingingSlice) {
        for (g in nextGroup until groups.size) {
            val group = groups[g]
            val start = notes[group.first].start
            if (start >= row.clipMs + 10) break
            val nextStart = groups.getOrNull(g+1)?.let { notes[it.first].start } ?: Int.MAX_VALUE
            val end = min(notes[group.last].end + (delays[g] ?: 0.0), nextStart.toDouble())
            val a = max(0, ((start-row.clipMs)*16).roundToInt())
            val b = min(SLICE, ((end-row.clipMs)*16).roundToInt())
            if (a < b) intervals.getOrPut(g) { ArrayList() }
                .add(SingingInterval(row.firstSample+a, row.firstSample+b))
        }
    }

    private fun settle(row: SingingSlice, naturalEnd: Boolean): SingingSlice {
        var result = row
        while (nextGroup < groups.size) {
            val range = groups[nextGroup]
            val end = notes[range.last].end
            if (row.clipMs + 10 < end + (if (naturalEnd) 0 else LAG)) break
            nextGroup++
            var lower = 0
            var original = 0
            var upper = 0
            val pending = intervals.remove(nextGroup-1).orEmpty()
            delays.remove(nextGroup-1)
            for (i in range) {
                val f = matches.remove(i) ?: continue
                f.sort()
                val median = (f[f.size/2] + f[(f.size-1)/2]) / 2
                val cents = 1200 * log2(median / notes[i].hz)
                when {
                    abs(cents) <= 50.000000001 -> original++
                    abs(cents+1200) <= 50.000000001 -> lower++
                    abs(cents-1200) <= 50.000000001 -> upper++
                }
            }
            val n = range.last-range.first+1
            val passed = if (difficulty <= 60) maxOf(lower,original,upper)*60 >= n*difficulty
                else original + max(lower,upper) == n && original*40 >= n*(difficulty-60)
            result = result.copy(phrases = result.phrases + SingingPhrase(notes[range.first].start,end,passed))
            if (passed) result = credit(result, pending)
        }
        return result
    }

    private fun credit(row: SingingSlice, intervals: List<SingingInterval>): SingingSlice {
        val before = totalSamples
        val credited = ArrayList<SingingInterval>()
        for (interval in intervals) {
            if (totalSamples == cap) break
            val size = min(cap-totalSamples, interval.endSample-interval.firstSample)
            credited += SingingInterval(interval.firstSample,interval.firstSample+size)
            totalSamples += size
        }
        return row.copy(totalSamples = totalSamples, intervals = row.intervals + credited,
            unlocked = row.unlocked || before < cap && totalSamples == cap)
    }
}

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
