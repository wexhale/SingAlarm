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
        const val PARAMETER_VERSION = "app-021-candidate-1"
        const val SAMPLE_RATE = 16000
        private const val SLICE = 160
        private const val WIN = 640
        private const val SEARCH = 1600
        private const val ACQ_WIN_8K = 4000
        private const val SEARCH_MIN_8K = -4800
        private const val SEARCH_MAX_8K = 1200
        private const val FFT_N = 16384
        private const val GCC_BIN_LO = 512
        private const val GCC_BIN_HI = 7168
        private const val GCC_SIGMA_MIN = 8.0
        private const val TAPS = 32
        private const val PRE_TAPS = 4
        private const val NLMS_MU = 0.25
        private const val NLMS_EPS = 1e-4
        private const val WEIGHT_MAX_NORM_SQ = 16.0
        private const val ENV_SLICES = 10
        private const val CAL_MIN_SLICES = 40
        private const val CAL_MAX_SLICES = 200
        private const val NOISE_FLOOR_DBFS = -52.0
        private const val PRE_MARGIN_MS = 80.0
        private const val POST_MARGIN_MS = 150.0
        private const val MAX_PHRASE_MS = 1500
        private const val SLIDING_WIN = 32
        private const val SLIDING_MIN_VALID = 16

        private fun biquadHpf(fc: Double, fs: Double): DoubleArray {
            val k = tan(PI * fc / fs)
            val norm = 1.0 / (1.0 + sqrt(2.0) * k + k * k)
            return doubleArrayOf(
                norm, -2.0 * norm, norm,
                2.0 * (k * k - 1.0) * norm,
                (1.0 - sqrt(2.0) * k + k * k) * norm
            )
        }

        private fun biquadLpf(fc: Double, fs: Double): DoubleArray {
            val k = tan(PI * fc / fs)
            val norm = 1.0 / (1.0 + sqrt(2.0) * k + k * k)
            val b0 = k * k * norm
            return doubleArrayOf(
                b0, 2.0 * b0, b0,
                2.0 * (k * k - 1.0) * norm,
                (1.0 - sqrt(2.0) * k + k * k) * norm
            )
        }

        private val HPF_COEFF = biquadHpf(80.0, 16000.0)
        private val LPF_COEFF = biquadLpf(1800.0, 16000.0)
        private val LP600_COEFF = biquadLpf(600.0, 16000.0)

        internal fun tolCents(difficulty: Int): Double = when {
            difficulty <= 30 -> 150.0 - 30.0 * (difficulty - 1) / 29.0
            difficulty <= 60 -> 120.0 - 35.0 * (difficulty - 31) / 29.0
            else -> 85.0 - 35.0 * (difficulty - 61) / 39.0
        }

        internal fun foldedCents(hz: Double, targetHz: Double): Double {
            val cents = 1200.0 * log2(hz / targetHz)
            val m = ((cents % 1200.0) + 1200.0) % 1200.0
            return min(m, 1200.0 - m)
        }
    }

    init {
        require(volume in 0..100 && difficulty in 0..100 && durationMs in 1..Long.MAX_VALUE / 16)
        require(reference.size in 1..MelodyTemplate.MAX_SAMPLES && frameMs in 1..2000)
        require(pitches.size.toLong() * frameMs <= reference.size / 8L)
    }

    private data class Note(val start: Int, var end: Int, val hz: Double, val group: Int)
    private data class RingSlot(
        var firstSample: Long = 0L,
        var endSample: Long = 0L,
        var validTarget: Boolean = false,
        var pitchHit: Boolean = false,
        var credited: Boolean = false
    )

    private val notes = ArrayList<Note>()
    private val groups = ArrayList<IntRange>()
    init {
        if (difficulty > 0) for ((i, value) in pitches.withIndex()) {
            if (value <= 0f) continue
            val start = i * frameMs
            val end = start + frameMs
            val last = notes.lastOrNull()
            if (last == null || last.end != start || start - notes[groups.last().first].start >= MAX_PHRASE_MS) {
                groups.add(notes.size..notes.size)
            } else if (abs(1200.0 * log2(value / last.hz)) <= 50.0) {
                last.end = end
                continue
            } else groups[groups.lastIndex] = groups.last().first..notes.size
            notes += Note(start, end, value.toDouble(), groups.lastIndex)
        }
    }

    private val refLen = reference.size * 2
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
    private val frameNorm = DoubleArray(SLICE)
    private val residual = DoubleArray(SLICE)
    private val mic8Buf = DoubleArray(ACQ_WIN_8K)
    private var mic8Filled = 0
    private val fftRe1 = DoubleArray(FFT_N)
    private val fftIm1 = DoubleArray(FFT_N)
    private val fftRe2 = DoubleArray(FFT_N)
    private val fftIm2 = DoubleArray(FFT_N)
    private val resWin = DoubleArray(WIN)
    private var resFilled = 0
    private val bpTmp1 = DoubleArray(WIN)
    private val bpTmp2 = DoubleArray(WIN)
    private val bpOut = DoubleArray(WIN)
    private val buf8k = DoubleArray(WIN / 2)
    private val cmndf = DoubleArray(125)
    private val weights = DoubleArray(TAPS)
    private val xVec = DoubleArray(TAPS)
    private val mBandState = DoubleArray(4)
    private val rBandState = DoubleArray(4)
    private val mLoPowers = DoubleArray(ENV_SLICES)
    private val mHiPowers = DoubleArray(ENV_SLICES)
    private val rLoPowers = DoubleArray(ENV_SLICES)
    private val rHiPowers = DoubleArray(ENV_SLICES)
    private var rLoDec = 0.0
    private var rHiDec = 0.0
    private var envIndex = 0
    private var envCount = 0
    private val calLo = ArrayDeque<Double>(CAL_MAX_SLICES + 1)
    private val calHi = ArrayDeque<Double>(CAL_MAX_SLICES + 1)
    private val calSorted = DoubleArray(CAL_MAX_SLICES)
    private var baseLoDb: Double? = null
    private var baseHiDb: Double? = null
    private var offset = 0
    private var aligned = false
    private var acqCounter = 0
    private var nextGroup = 0
    private val matches = HashMap<Int, MutableList<Double>>()
    private val intervals = HashMap<Int, MutableList<SingingInterval>>()
    private val ring = Array(SLIDING_WIN) { RingSlot() }
    private var ringHead = 0
    private var ringCount = 0
    private var lastSlice: SingingSlice? = null

    fun process(pcm: ShortArray, from: Int, count: Int, generation: Long, firstSample: Long,
                clipMs: Double, naturalEnd: Boolean = false, emit: (SingingSlice) -> Unit) {
        require(from >= 0 && count >= 0 && from <= pcm.size - count)
        require(generation >= 0 && firstSample in 0..Long.MAX_VALUE - count && clipMs.isFinite())
        if (generation < this.generation || generation == this.generation && ended) return
        val skip = if (generation == this.generation) (next - firstSample).coerceIn(0, count.toLong()).toInt() else 0
        if (count > 0 && skip == count) return
        val start = firstSample + skip
        val initial = (clipMs * 16).roundToLong() + skip
        if (generation != this.generation || start != next || abs(initial - (clip + (start - anchor))) > SEARCH) {
            this.generation = generation
            next = start
            anchor = start
            clip = initial
            filled = 0
            offset = 0
            aligned = false
            acqCounter = 0
            weights.fill(0.0)
            mic8Filled = 0
            resFilled = 0
            envIndex = 0
            envCount = 0
            mBandState.fill(0.0)
            rBandState.fill(0.0)
            mLoPowers.fill(0.0)
            mHiPowers.fill(0.0)
            rLoPowers.fill(0.0)
            rHiPowers.fill(0.0)
            rLoDec = 0.0
            rHiDec = 0.0
            calLo.clear()
            calHi.clear()
            baseLoDb = null
            baseHiDb = null
            matches.clear()
            intervals.clear()
            ringHead = 0
            ringCount = 0
            lastSlice = null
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
                val row = analyze(clip + (next - SLICE - anchor), naturalEnd && limit - cursor < SLICE)
                lastSlice = row
                emit(row)
            }
        }
        if (naturalEnd) {
            val row = lastSlice
            if (row != null && difficulty > 30) {
                val settlement = settle(row.copy(phrases = emptyList(), intervals = emptyList(), unlocked = false), true)
                if (settlement.phrases.isNotEmpty()) emit(settlement)
            }
            ended = true
        }
    }

    private fun ref16(idx: Long): Double {
        if (idx < 0L || idx >= refLen.toLong()) return 0.0
        val i = idx.toInt()
        val half = i ushr 1
        val a = reference[half] / 32768.0
        return if ((i and 1) == 0) a else 0.5 * (a + reference[min(half + 1, reference.lastIndex)] / 32768.0)
    }

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n ushr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit ushr 1
            }
            j = j xor bit
            if (i < j) {
                var tmp = re[i]; re[i] = re[j]; re[j] = tmp
                tmp = im[i]; im[i] = im[j]; im[j] = tmp
            }
        }
        var len = 2
        while (len <= n) {
            val ang = (if (inverse) 2.0 else -2.0) * PI / len
            val wLenRe = cos(ang)
            val wLenIm = sin(ang)
            val half = len ushr 1
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }

    private var gccOffset8 = 0
    private var gccSigma = 0.0

    private fun gccPhat8k(winStart8: Long) {
        val rLo = winStart8 + SEARCH_MIN_8K
        val refWinLen = ACQ_WIN_8K + (SEARCH_MAX_8K - SEARCH_MIN_8K)
        fftRe1.fill(0.0)
        fftIm1.fill(0.0)
        for (i in 0 until refWinLen) {
            val idx = rLo + i
            if (idx in 0 until reference.size) {
                fftRe1[i] = reference[idx.toInt()] / 32768.0
            }
        }
        fftRe2.fill(0.0)
        fftIm2.fill(0.0)
        mic8Buf.copyInto(fftRe2, 0, 0, ACQ_WIN_8K)
        fft(fftRe1, fftIm1, false)
        fft(fftRe2, fftIm2, false)
        for (k in 0 until FFT_N) {
            if (k < GCC_BIN_LO || k > GCC_BIN_HI) {
                if (k <= FFT_N / 2) {
                    fftRe1[k] = 0.0
                    fftIm1[k] = 0.0
                    if (k > 0 && k < FFT_N / 2) {
                        fftRe1[FFT_N - k] = 0.0
                        fftIm1[FFT_N - k] = 0.0
                    }
                }
            }
        }
        for (k in GCC_BIN_LO..GCC_BIN_HI) {
            val xr = fftRe1[k] * fftRe2[k] + fftIm1[k] * fftIm2[k]
            val xi = fftIm1[k] * fftRe2[k] - fftRe1[k] * fftIm2[k]
            val mag = hypot(xr, xi)
            val wr = if (mag > 1e-12) xr / mag else 0.0
            val wi = if (mag > 1e-12) xi / mag else 0.0
            fftRe1[k] = wr
            fftIm1[k] = wi
            fftRe1[FFT_N - k] = wr
            fftIm1[FFT_N - k] = -wi
        }
        fft(fftRe1, fftIm1, true)
        val validLen = SEARCH_MAX_8K - SEARCH_MIN_8K + 1
        var sumSq = 0.0
        var bestIdx = 0
        var bestAbs = 0.0
        for (i in 0 until validLen) {
            val v = fftRe1[i]
            sumSq += v * v
            val av = abs(v)
            if (av > bestAbs) {
                bestAbs = av
                bestIdx = i
            }
        }
        val std = sqrt(sumSq / validLen)
        if (std < 1e-12) {
            gccOffset8 = 0
            gccSigma = 0.0
        } else {
            gccOffset8 = SEARCH_MIN_8K + bestIdx
            gccSigma = bestAbs / std
        }
    }

    private fun calPercentile90(q: ArrayDeque<Double>): Double {
        val n = q.size
        var idx = 0
        for (v in q) calSorted[idx++] = v
        java.util.Arrays.sort(calSorted, 0, n)
        return calSorted[(0.90 * (n - 1)).toInt()]
    }

    private var splitLo = 0.0
    private var splitHi = 0.0

    private fun splitBandFrame(src: DoubleArray, st: DoubleArray) {
        val b0 = LP600_COEFF[0]; val b1 = LP600_COEFF[1]; val b2 = LP600_COEFF[2]
        val a1 = LP600_COEFF[3]; val a2 = LP600_COEFF[4]
        var x1 = st[0]; var x2 = st[1]; var y1 = st[2]; var y2 = st[3]
        var loSum = 0.0
        var hiSum = 0.0
        for (i in 0 until SLICE) {
            val x0 = src[i]
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            val h0 = x0 - y0
            loSum += y0 * y0
            hiSum += h0 * h0
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
        }
        st[0] = x1; st[1] = x2; st[2] = y1; st[3] = y2
        splitLo = loSum / SLICE
        splitHi = hiSum / SLICE
    }

    private fun splitBandRef(at: Long, st: DoubleArray) {
        val b0 = LP600_COEFF[0]; val b1 = LP600_COEFF[1]; val b2 = LP600_COEFF[2]
        val a1 = LP600_COEFF[3]; val a2 = LP600_COEFF[4]
        var x1 = st[0]; var x2 = st[1]; var y1 = st[2]; var y2 = st[3]
        var loSum = 0.0
        var hiSum = 0.0
        for (i in 0 until SLICE) {
            val x0 = ref16(at + i)
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            val h0 = x0 - y0
            loSum += y0 * y0
            hiSum += h0 * h0
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
        }
        st[0] = x1; st[1] = x2; st[2] = y1; st[3] = y2
        splitLo = loSum / SLICE
        splitHi = hiSum / SLICE
    }

    private fun analyze(initial: Long, naturalEnd: Boolean): SingingSlice {
        for (i in 0 until SLICE) frameNorm[i] = frame[i] / 32768.0
        if (mic8Filled < ACQ_WIN_8K) {
            for (i in 0 until 80) mic8Buf[mic8Filled + i] = 0.5 * (frameNorm[2 * i] + frameNorm[2 * i + 1])
            mic8Filled += 80
        } else {
            mic8Buf.copyInto(mic8Buf, 0, 80, ACQ_WIN_8K)
            val base = ACQ_WIN_8K - 80
            for (i in 0 until 80) mic8Buf[base + i] = 0.5 * (frameNorm[2 * i] + frameNorm[2 * i + 1])
        }

        if (!aligned && mic8Filled == ACQ_WIN_8K) {
            if (acqCounter % 25 == 0) {
                val winStart8 = Math.floorDiv(initial - (2L * ACQ_WIN_8K - SLICE), 2L)
                gccPhat8k(winStart8)
                if (gccSigma >= GCC_SIGMA_MIN) {
                    aligned = true
                    offset = gccOffset8 * 2
                    weights.fill(0.0)
                    envIndex = 0
                    envCount = 0
                    mBandState.fill(0.0)
                    rBandState.fill(0.0)
                    mLoPowers.fill(0.0)
                    mHiPowers.fill(0.0)
                    rLoPowers.fill(0.0)
                    rHiPowers.fill(0.0)
                    rLoDec = 0.0
                    rHiDec = 0.0
                    calLo.clear()
                    calHi.clear()
                    baseLoDb = null
                    baseHiDb = null
                }
            }
            acqCounter++
        }

        val at = initial + offset
        val inBounds = at >= 0L && at <= (refLen - SLICE).toLong()
        splitBandFrame(frameNorm, mBandState)
        val ml = splitLo
        val mh = splitHi
        if (aligned && inBounds) {
            splitBandRef(at, rBandState)
            rLoDec = max(splitLo, rLoDec * 0.90)
            rHiDec = max(splitHi, rHiDec * 0.90)
            mLoPowers[envIndex] = ml
            mHiPowers[envIndex] = mh
            rLoPowers[envIndex] = rLoDec
            rHiPowers[envIndex] = rHiDec
            envIndex = (envIndex + 1) % ENV_SLICES
            envCount = min(ENV_SLICES, envCount + 1)
        }
        val envReady = aligned && inBounds && envCount == ENV_SLICES
        fun toDb(p: Double): Double? = if (p > 0.0) 10.0 * log10(p) else null
        var mlSum = 0.0; var mhSum = 0.0; var rlSum = 0.0; var rhSum = 0.0
        if (envReady) {
            for (i in 0 until ENV_SLICES) {
                mlSum += mLoPowers[i]; mhSum += mHiPowers[i]
                rlSum += rLoPowers[i]; rhSum += rHiPowers[i]
            }
        }
        val mlDb = if (envReady) toDb(mlSum / ENV_SLICES) else null
        val mhDb = if (envReady) toDb(mhSum / ENV_SLICES) else null
        val rlDb = if (envReady) toDb(rlSum / ENV_SLICES) else null
        val rhDb = if (envReady) toDb(rhSum / ENV_SLICES) else null

        if (envReady) {
            if (mlDb != null && rlDb != null && rlDb > -45.0) {
                val rat = mlDb - rlDb
                val cur = baseLoDb
                if (cur == null) {
                    calLo.addLast(rat)
                    if (calLo.size >= CAL_MIN_SLICES) baseLoDb = calPercentile90(calLo)
                } else if (rat <= cur + 0.5) {
                    calLo.addLast(rat)
                    if (calLo.size > CAL_MAX_SLICES) calLo.removeFirst()
                    baseLoDb = max(cur - 0.005, calPercentile90(calLo))
                }
            }
            if (mhDb != null && rhDb != null && rhDb > -45.0) {
                val rat = mhDb - rhDb
                val cur = baseHiDb
                if (cur == null) {
                    calHi.addLast(rat)
                    if (calHi.size >= CAL_MIN_SLICES) baseHiDb = calPercentile90(calHi)
                } else if (rat <= cur + 0.5) {
                    calHi.addLast(rat)
                    if (calHi.size > CAL_MAX_SLICES) calHi.removeFirst()
                    baseHiDb = max(cur - 0.005, calPercentile90(calHi))
                }
            }
        }

        val trusted = envReady && baseLoDb != null && baseHiDb != null
        val marginDb = 2.0 + 0.06 * volume
        val totMarginDb = 1.5 + 0.03 * volume
        val expLo = if (trusted) max(-55.0, (rlDb ?: -55.0) + baseLoDb!!) else -55.0
        val expHi = if (trusted) max(NOISE_FLOOR_DBFS, (rhDb ?: NOISE_FLOOR_DBFS) + baseHiDb!!) else NOISE_FLOOR_DBFS
        val expectedEchoDb = if (trusted) {
            10.0 * log10(10.0.pow(expLo / 10.0) + 10.0.pow(expHi / 10.0))
        } else NOISE_FLOOR_DBFS
        val micEnvDb = if (envReady) toDb((mlSum + mhSum) / ENV_SLICES) else null
        val validLo = trusted && mlDb != null && mlDb > expLo + marginDb
        val validHi = trusted && mhDb != null && mhDb > expHi + marginDb + 1.5
        val valid = (validLo || validHi) && micEnvDb != null && micEnvDb > expectedEchoDb + totMarginDb

        // 32-tap causal NLMS for residual pitch extraction (adapts only on clean playback slices)
        val sliceLoDb = toDb(ml)
        val sliceHiDb = toDb(mh)
        val nlmsLearn = aligned && inBounds && !valid &&
            (!trusted || ((sliceLoDb == null || sliceLoDb <= expLo + 0.5) &&
                (sliceHiDb == null || sliceHiDb <= expHi + 1.0)))
        if (aligned && inBounds) {
            for (s in 0 until SLICE) {
                val baseIdx = at + s + PRE_TAPS
                var xNormSq = 0.0
                var pred = 0.0
                for (k in 0 until TAPS) {
                    val xv = ref16(baseIdx - k)
                    xVec[k] = xv
                    xNormSq += xv * xv
                    pred += weights[k] * xv
                }
                val err = frameNorm[s] - pred
                residual[s] = err
                if (nlmsLearn) {
                    val step = NLMS_MU * err / (NLMS_EPS + xNormSq)
                    var sumSq = 0.0
                    for (k in 0 until TAPS) {
                        val wk = weights[k] + step * xVec[k]
                        weights[k] = wk
                        sumSq += wk * wk
                    }
                    if (sumSq > WEIGHT_MAX_NORM_SQ) {
                        val scale = 4.0 / sqrt(sumSq)
                        for (k in 0 until TAPS) weights[k] *= scale
                    }
                }
            }
        } else {
            frameNorm.copyInto(residual)
        }

        val playback = if (trusted) expectedEchoDb else null
        val level = if (trusted) micEnvDb else null
        val time = at / 16.0
        val hz = if (difficulty > 0 && valid) {
            if (resFilled < WIN) {
                residual.copyInto(resWin, resFilled)
                resFilled += SLICE
            } else {
                resWin.copyInto(resWin, 0, SLICE, WIN)
                residual.copyInto(resWin, WIN - SLICE)
            }
            if (resFilled == WIN) yinPitch() else null
        } else {
            resFilled = 0
            null
        }

        if (lastSlice == null && difficulty > 30) {
            nextGroup = 0
            while (nextGroup < groups.size && notes[groups[nextGroup].first].start < time) nextGroup++
        }
        val sliceStart = next - SLICE
        val row = SingingSlice(
            generation, sliceStart, next, time, if (trusted) offset / 16.0 else null,
            playback, level, hz, valid, emptyList(), emptyList(), totalSamples, false
        )
        if (difficulty == 0) {
            return if (valid) credit(row, listOf(SingingInterval(sliceStart, next))) else row
        }
        if (difficulty <= 30) {
            return scoreSliding(row)
        }
        if (valid && hz != null) assignUnique(row, hz)
        if (valid) collectVolume(row)
        return settle(row, naturalEnd)
    }

    private fun applyBiquad(src: DoubleArray, dst: DoubleArray, c: DoubleArray) {
        val b0 = c[0]; val b1 = c[1]; val b2 = c[2]; val a1 = c[3]; val a2 = c[4]
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in 0 until WIN) {
            val x0 = src[i]
            val y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            dst[i] = y0
            x2 = x1; x1 = x0
            y2 = y1; y1 = y0
        }
    }

    private fun yinPitch(): Double? {
        applyBiquad(resWin, bpTmp1, HPF_COEFF)
        applyBiquad(bpTmp1, bpTmp2, LPF_COEFF)
        applyBiquad(bpTmp2, bpOut, LPF_COEFF)
        for (i in 0 until WIN / 2) buf8k[i] = 0.5 * (bpOut[2 * i] + bpOut[2 * i + 1])
        val wLen = 160
        val tauMin = 5
        val tauMax = 123
        cmndf[0] = 1.0
        var running = 0.0
        for (tau in 1..tauMax + 1) {
            var sum = 0.0
            for (j in 0 until wLen) {
                val d = buf8k[j] - buf8k[j + tau]
                sum += d * d
            }
            running += sum
            cmndf[tau] = if (running > 1e-12) sum * tau / running else 1.0
        }
        var bestTau = -1
        for (tau in tauMin..tauMax) {
            if (cmndf[tau] < 0.25 && cmndf[tau] <= cmndf[tau - 1] && cmndf[tau] < cmndf[tau + 1]) {
                bestTau = tau
                break
            }
        }
        if (bestTau < 0) {
            var minIdx = tauMin
            var minVal = cmndf[tauMin]
            for (tau in tauMin + 1..tauMax) {
                if (cmndf[tau] < minVal) {
                    minVal = cmndf[tau]
                    minIdx = tau
                }
            }
            if (minVal < 0.20) bestTau = minIdx else return null
        }
        val denom = 2.0 * (cmndf[bestTau - 1] - 2.0 * cmndf[bestTau] + cmndf[bestTau + 1])
        val delta = if (abs(denom) >= 1e-12) {
            ((cmndf[bestTau - 1] - cmndf[bestTau + 1]) / denom).coerceIn(-0.5, 0.5)
        } else 0.0
        val hz = 8000.0 / (bestTau + delta)
        return hz.takeIf { it in 65.0..1600.0 }
    }

    private fun scoreSliding(row: SingingSlice): SingingSlice {
        val t = row.clipMs
        val hz = row.hz
        var inTarget = false
        var bestFc = Double.POSITIVE_INFINITY
        val tol = tolCents(difficulty) + 1e-9
        for (i in notes.indices) {
            val note = notes[i]
            if (t >= note.start - PRE_MARGIN_MS && t <= note.end + POST_MARGIN_MS) {
                inTarget = true
                if (hz != null) {
                    val fc = foldedCents(hz, note.hz)
                    if (fc < bestFc) bestFc = fc
                }
            }
        }
        val validTarget = row.valid && inTarget
        val pitchHit = validTarget && bestFc <= tol
        val slot = if (ringCount < SLIDING_WIN) {
            val idx = (ringHead + ringCount) % SLIDING_WIN
            ringCount++
            ring[idx]
        } else {
            val idx = ringHead
            ringHead = (ringHead + 1) % SLIDING_WIN
            ring[idx]
        }
        slot.firstSample = row.firstSample
        slot.endSample = row.endSample
        slot.validTarget = validTarget
        slot.pitchHit = pitchHit
        slot.credited = false

        var vtCount = 0
        var phCount = 0
        for (i in 0 until ringCount) {
            val s = ring[(ringHead + i) % SLIDING_WIN]
            if (s.validTarget) vtCount++
            if (s.pitchHit) phCount++
        }
        val minRatio = 0.10 + 0.20 * (difficulty - 1) / 29.0
        val reqHits = max(2, ceil(vtCount * minRatio).toInt())
        if (vtCount >= SLIDING_MIN_VALID && phCount >= reqHits) {
            val pending = ArrayList<SingingInterval>()
            for (i in 0 until ringCount) {
                val s = ring[(ringHead + i) % SLIDING_WIN]
                if (s.validTarget && !s.credited) {
                    s.credited = true
                    pending += SingingInterval(s.firstSample, s.endSample)
                }
            }
            if (pending.isNotEmpty()) return credit(row, pending)
        }
        return row
    }

    private fun assignUnique(row: SingingSlice, hz: Double) {
        val t = row.clipMs
        var bestIdx = -1
        var bestExact = 2
        var bestFc = Double.POSITIVE_INFINITY
        var bestDist = Double.POSITIVE_INFINITY
        for (idx in notes.indices) {
            val note = notes[idx]
            if (note.group < nextGroup) continue
            if (t >= note.start - PRE_MARGIN_MS && t <= note.end + POST_MARGIN_MS) {
                val exact = if (t >= note.start && t < note.end) 0 else 1
                val fc = foldedCents(hz, note.hz)
                val dist = abs(t - 0.5 * (note.start + note.end))
                val better = bestIdx < 0 ||
                    exact < bestExact ||
                    (exact == bestExact && (fc < bestFc ||
                        (fc == bestFc && (dist < bestDist ||
                            (dist == bestDist && idx < bestIdx)))))
                if (better) {
                    bestIdx = idx
                    bestExact = exact
                    bestFc = fc
                    bestDist = dist
                }
            }
        }
        if (bestIdx >= 0) {
            matches.getOrPut(bestIdx) { ArrayList() }.add(hz)
        }
    }

    private fun collectVolume(row: SingingSlice) {
        val t = row.clipMs
        for (g in nextGroup until groups.size) {
            val group = groups[g]
            val begin = notes[group.first].start
            if (begin >= t + 10.0) break
            var end = notes[group.last].end + POST_MARGIN_MS
            val nextStart = groups.getOrNull(g + 1)?.let { notes[it.first].start }
            if (nextStart != null) end = min(end, nextStart.toDouble())
            val a = max(0, ((begin - t) * 16.0).roundToInt())
            val b = min(SLICE, ((end - t) * 16.0).roundToInt())
            if (a < b) {
                intervals.getOrPut(g) { ArrayList() }
                    .add(SingingInterval(row.firstSample + a, row.firstSample + b))
            }
        }
    }

    private fun settle(row: SingingSlice, naturalEnd: Boolean): SingingSlice {
        var result = row
        val tol = tolCents(difficulty) + 1e-9
        while (nextGroup < groups.size) {
            val range = groups[nextGroup]
            val end = notes[range.last].end
            if (row.clipMs + 10.0 < end + (if (naturalEnd) 0.0 else POST_MARGIN_MS)) break
            nextGroup++
            var lower = 0
            var original = 0
            var upper = 0
            val pending = intervals.remove(nextGroup - 1).orEmpty()
            for (i in range) {
                val f = matches.remove(i) ?: continue
                f.sort()
                val median = (f[f.size / 2] + f[(f.size - 1) / 2]) / 2.0
                val cents = 1200.0 * log2(median / notes[i].hz)
                when {
                    abs(cents) <= tol -> original++
                    abs(cents + 1200.0) <= tol -> lower++
                    abs(cents - 1200.0) <= tol -> upper++
                }
            }
            val n = range.last - range.first + 1
            val bestSingle = maxOf(lower, original, upper)
            val passed = if (difficulty <= 60) {
                val ratio = 0.30 + 0.25 * (difficulty - 31) / 29.0
                bestSingle >= ceil(n * ratio).toInt()
            } else {
                val totalHits = original + max(lower, upper)
                val totalRatio = 0.55 + 0.30 * (difficulty - 61) / 39.0
                val origRatio = 0.30 + 0.70 * (difficulty - 61) / 39.0
                bestSingle >= ceil(n * 0.55).toInt() &&
                    totalHits >= ceil(n * totalRatio).toInt() &&
                    original >= ceil(totalHits * origRatio).toInt()
            }
            result = result.copy(phrases = result.phrases + SingingPhrase(notes[range.first].start, end, passed))
            if (passed) result = credit(result, pending)
        }
        return result
    }

    private fun credit(row: SingingSlice, intervals: List<SingingInterval>): SingingSlice {
        val before = totalSamples
        val credited = ArrayList<SingingInterval>()
        for (interval in intervals) {
            if (totalSamples == cap) break
            val size = min(cap - totalSamples, interval.endSample - interval.firstSample)
            credited += SingingInterval(interval.firstSample, interval.firstSample + size)
            totalSamples += size
        }
        return row.copy(
            totalSamples = totalSamples,
            intervals = row.intervals + credited,
            unlocked = row.unlocked || before < cap && totalSamples == cap
        )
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
