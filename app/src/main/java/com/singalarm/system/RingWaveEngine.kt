package com.singalarm.system

import com.singalarm.audio.MelodyTemplate
import kotlin.math.*

/**
 * Pure-Kotlin state and physics engine for the ringing & singing wave visualization (APP-030).
 * Keeps all signal processing, critically damped springs, 1.0s lookahead melody trail,
 * and singing comparison trail decoupled from Android Views for deterministic JVM testing.
 */
internal class RingWaveEngine {
    data class UserSample(val pitch: Float, val volume: Float, val match: Float)

    private class Spring(var x: Float = 0f, var v: Float = 0f) {
        fun step(target: Float, omega: Float, dt: Float): Float {
            val e = exp(-omega * dt)
            val dx = x - target
            val vel = v
            x = target + (dx + (vel + omega * dx) * dt) * e
            v = (vel - (vel + omega * dx) * omega * dt) * e
            return x
        }

        fun reset(value: Float) {
            x = value
            v = 0f
        }
    }

    private val rawBands = FloatArray(BANDS)
    private val bandPeaks = FloatArray(BANDS) { 0.25f }
    private val barSprings = Array(BARS) { Spring(0.12f) }
    val barHeights = FloatArray(BARS) { 0.12f }

    private val spIntensity = Spring(0.2f)
    private val spAmp = Spring(0.16f)
    private val spPitchNow = Spring(0f)
    private val spPitchLead = Spring(0f)
    private val spUserDev = Spring(0f)
    private val spUserVol = Spring(0f)
    private val spUserMatch = Spring(0f)

    var intensity: Float = 0.2f
        private set
    var amp: Float = 0.16f
        private set
    var pitchNow: Float = 0f
        private set
    var pitchLead: Float = 0f
        private set
    var userDev: Float = 0f
        private set
    var userVol: Float = 0f
        private set
    var userMatch: Float = 0f
        private set

    private var clockSec: Float = 0f
    private var globalPeak: Float = 0.26f
    private var bassAvg: Float = 0.20f
    private var lastBeatSec: Float = -9f
    private var beatKick: Float = 0f
    private var isPlaying: Boolean = false
    private var hasTemplate: Boolean = false

    private var targetPitchNow: Float = 0f
    private var targetPitchLead: Float = 0f
    private var targetUserDev: Float = 0f
    private var targetUserVol: Float = 0f
    private var matchedHint: Boolean? = null
    private var lastVoiceUpdateSec: Float = -9f
    private var lastTemplate: MelodyTemplate? = null
    private var medianLog2Hz: Float = log2(220f)

    // Circular-like ring lists for 45Hz fixed-step trails
    private val origLeadBuf = FloatArray(ORIG_TRAIL_MAX)
    var origTrailSize: Int = 0
        private set
    private var origHeadIdx: Int = 0

    private val userPitchBuf = FloatArray(USER_TRAIL_MAX)
    private val userVolBuf = FloatArray(USER_TRAIL_MAX)
    private val userMatchBuf = FloatArray(USER_TRAIL_MAX)
    var userTrailSize: Int = 0
        private set
    private var userHeadIdx: Int = 0

    private var trailAccSec: Float = 0f
    private var pendingBeat: Boolean = false
    private var latestBass: Float = 0f
    private var latestLvl: Float = 0f

    fun origTrailAt(indexFromOldest: Int): Float {
        val oldest = (origHeadIdx - origTrailSize + ORIG_TRAIL_MAX) % ORIG_TRAIL_MAX
        return origLeadBuf[(oldest + indexFromOldest) % ORIG_TRAIL_MAX]
    }

    fun userTrailPitchAt(indexFromOldest: Int): Float {
        val oldest = (userHeadIdx - userTrailSize + USER_TRAIL_MAX) % USER_TRAIL_MAX
        return userPitchBuf[(oldest + indexFromOldest) % USER_TRAIL_MAX]
    }

    fun userTrailVolAt(indexFromOldest: Int): Float {
        val oldest = (userHeadIdx - userTrailSize + USER_TRAIL_MAX) % USER_TRAIL_MAX
        return userVolBuf[(oldest + indexFromOldest) % USER_TRAIL_MAX]
    }

    fun userTrailMatchAt(indexFromOldest: Int): Float {
        val oldest = (userHeadIdx - userTrailSize + USER_TRAIL_MAX) % USER_TRAIL_MAX
        return userMatchBuf[(oldest + indexFromOldest) % USER_TRAIL_MAX]
    }

    fun reset() {
        rawBands.fill(0f)
        bandPeaks.fill(0.25f)
        barSprings.forEach { it.reset(0.12f) }
        barHeights.fill(0.12f)
        spIntensity.reset(0.2f)
        spAmp.reset(0.16f)
        spPitchNow.reset(0f)
        spPitchLead.reset(0f)
        spUserDev.reset(0f)
        spUserVol.reset(0f)
        spUserMatch.reset(0f)
        intensity = 0.2f
        amp = 0.16f
        pitchNow = 0f
        pitchLead = 0f
        userDev = 0f
        userVol = 0f
        userMatch = 0f
        clockSec = 0f
        globalPeak = 0.26f
        bassAvg = 0.20f
        lastBeatSec = -9f
        beatKick = 0f
        origTrailSize = 0
        origHeadIdx = 0
        userTrailSize = 0
        userHeadIdx = 0
        trailAccSec = 0f
        pendingBeat = false
        lastVoiceUpdateSec = -9f
        matchedHint = null
    }

    /**
     * Feeds the current playback position & MelodyTemplate (if available).
     * Extracts 40 lightweight sub-band energies from template.reference (8kHz PCM)
     * and looks up both current pitch and 1.0s-ahead pitch from template.pitches.
     */
    fun feedMusic(positionMs: Long?, template: MelodyTemplate?, playing: Boolean) {
        isPlaying = playing
        if (!playing) {
            for (i in 0 until BANDS) rawBands[i] *= 0.88f
            latestLvl *= 0.88f
            latestBass *= 0.88f
            return
        }
        if (template != null && positionMs != null && positionMs >= 0L) {
            if (template !== lastTemplate) {
                lastTemplate = template
                medianLog2Hz = computeMedianLog2Hz(template.pitches)
            }
            hasTemplate = true
            extractPcmBands(template.reference, positionMs)
            targetPitchNow = sampleNormalizedPitch(template.pitches, positionMs, medianLog2Hz)
            targetPitchLead = sampleNormalizedPitch(template.pitches, positionMs + LEAD_MS, medianLog2Hz)
        } else {
            hasTemplate = false
            synthesizeFallbackMusic(clockSec)
        }
    }

    /**
     * Feeds a real microphone PCM block (typically 16kHz) and optional scorer match hint.
     */
    fun feedVoice(block: ShortArray, sampleRate: Int, matched: Boolean? = null) {
        if (block.isEmpty() || sampleRate <= 0) return
        var sumSq = 0.0
        for (s in block) {
            val f = s / 32768.0
            sumSq += f * f
        }
        val rms = sqrt(sumSq / block.size).toFloat()
        lastVoiceUpdateSec = clockSec
        matchedHint = matched
        if (rms < 0.016f) {
            targetUserVol = 0f
            targetUserDev = 0f
            return
        }
        targetUserVol = ((rms - 0.014f) * 6.5f).coerceIn(0f, 1f)
        val hz = estimatePitchHz(block, sampleRate)
        if (hz in 75f..700f) {
            val userNorm = ((log2(hz) - medianLog2Hz) * PITCH_SCALE).coerceIn(-0.95f, 0.95f)
            val rawDev = (userNorm - pitchNow).coerceIn(-0.9f, 0.9f)
            targetUserDev = if (matched == true) (rawDev * 0.25f).coerceIn(-0.15f, 0.15f) else rawDev
        } else if (matched == true) {
            targetUserDev = 0f
        }
    }

    /**
     * Direct injection hook for deterministic JVM unit testing of arbitrary band & pitch signals.
     */
    internal fun feedTestBands(bands: FloatArray, pitchNowNorm: Float, pitchLeadNorm: Float, beat: Boolean, playing: Boolean = true) {
        isPlaying = playing
        hasTemplate = true
        val n = minOf(BANDS, bands.size)
        var sum = 0f
        var bassSum = 0f
        for (i in 0 until n) {
            val v = bands[i].coerceIn(0f, 1f)
            rawBands[i] = v
            sum += v
            if (i < 6) bassSum += v
        }
        latestLvl = if (n > 0) sum / n else 0f
        latestBass = bassSum / 6f
        if (beat) pendingBeat = true
        targetPitchNow = pitchNowNorm.coerceIn(-1f, 1f)
        targetPitchLead = pitchLeadNorm.coerceIn(-1f, 1f)
    }

    internal fun feedTestVoice(dev: Float, vol: Float, matched: Boolean? = null) {
        targetUserDev = dev.coerceIn(-1f, 1f)
        targetUserVol = vol.coerceIn(0f, 1f)
        matchedHint = matched
        lastVoiceUpdateSec = clockSec
    }

    fun step(rawDtSec: Float) {
        val dt = rawDtSec.coerceIn(0.004f, 0.05f)
        clockSec += dt

        if (!hasTemplate && isPlaying) {
            synthesizeFallbackMusic(clockSec)
        }

        // Decay voice to silent if no mic block arrived recently (> 320ms)
        if (clockSec - lastVoiceUpdateSec > 0.32f) {
            targetUserVol = 0f
            targetUserDev = 0f
            matchedHint = null
        }

        globalPeak = maxOf(latestLvl, globalPeak - dt * 0.014f, 0.22f)
        for (k in 0 until BANDS) {
            bandPeaks[k] = maxOf(rawBands[k], bandPeaks[k] - dt * 0.08f, 0.16f)
        }

        val rawI = if (isPlaying) ((latestLvl / globalPeak - 0.14f) / 0.80f).coerceIn(0f, 1f) else 0f
        intensity = spIntensity.step(rawI, if (rawI > spIntensity.x) 15f else 6.5f, dt)

        val beatNow = pendingBeat || (isPlaying && latestBass > bassAvg * 1.22f && latestBass > 0.18f && clockSec - lastBeatSec > 0.25f)
        pendingBeat = false
        if (beatNow) {
            lastBeatSec = clockSec
            beatKick = minOf(1f, 0.28f + 0.72f * (latestBass / globalPeak).coerceIn(0f, 1f))
        }
        bassAvg = bassAvg * 0.94f + latestBass * 0.06f
        beatKick *= exp(-dt * 4.5f)

        val tgtAmp = if (isPlaying) (0.10f + 0.64f * intensity + 0.48f * beatKick * (0.3f + 0.7f * intensity)).coerceIn(0f, 1f) else 0.08f
        amp = spAmp.step(tgtAmp, if (tgtAmp > spAmp.x) 22f else 7.5f, dt)

        // 40 bars: per-bin dynamic normalization + gliding active-band sampling + uneven wave + tanh soft compression
        val drift = clockSec * 1.8f
        val activeSpan = BANDS - 2
        for (i in 0 until BARS) {
            val pos = ((i * 9.3f + drift) % activeSpan) + 1f
            val k0 = pos.toInt().coerceIn(0, BANDS - 2)
            val frac = pos - k0
            val b0 = rawBands[k0] / bandPeaks[k0]
            val b1 = rawBands[k0 + 1] / bandPeaks[k0 + 1]
            val band = b0 + (b1 - b0) * frac
            val wave = 0.38f + 0.62f * (0.5f + 0.5f * sin(i * 0.78f - clockSec * 1.15f) * cos(i * 0.41f + clockSec * 0.72f))
            val raw = if (isPlaying) (0.04f + 0.92f * tanh((band * wave * (0.32f + 1.12f * amp)).toDouble()).toFloat()) else 0.05f
            val sp = barSprings[i]
            barHeights[i] = sp.step(raw, if (raw > sp.x) 15f else 6.5f, dt).coerceIn(0.03f, 1f)
        }

        val pitchOmega = if (hasTemplate) 12f else 9f
        pitchNow = spPitchNow.step(if (isPlaying) targetPitchNow else 0f, pitchOmega, dt).coerceIn(-1f, 1f)
        pitchLead = spPitchLead.step(if (isPlaying) targetPitchLead else 0f, pitchOmega, dt).coerceIn(-1f, 1f)

        userDev = spUserDev.step(targetUserDev, 11f, dt).coerceIn(-1f, 1f)
        userVol = spUserVol.step(targetUserVol, if (targetUserVol > spUserVol.x) 12f else 7.5f, dt).coerceIn(0f, 1f)
        val rawMatch = when {
            userVol <= 0.14f -> 0f
            matchedHint == true -> maxOf(0.85f, (1f - abs(userDev) / 0.32f).coerceIn(0f, 1f))
            else -> (1f - abs(userDev) / 0.28f).coerceIn(0f, 1f)
        }
        userMatch = spUserMatch.step(rawMatch, 9.5f, dt).coerceIn(0f, 1f)

        // Fixed 45Hz trail sampling (step = 22ms; 45 steps = 0.99s ≈ 1.0s)
        trailAccSec += dt
        while (trailAccSec >= TRAIL_STEP_SEC) {
            trailAccSec -= TRAIL_STEP_SEC
            pushOrig(pitchLead.coerceIn(-1f, 1f))
            pushUser((pitchNow + userDev).coerceIn(-1f, 1f), userVol, userMatch)
        }
    }

    private fun pushOrig(p: Float) {
        origLeadBuf[origHeadIdx] = p
        origHeadIdx = (origHeadIdx + 1) % ORIG_TRAIL_MAX
        if (origTrailSize < ORIG_TRAIL_MAX) origTrailSize++
    }

    private fun pushUser(p: Float, vol: Float, match: Float) {
        userPitchBuf[userHeadIdx] = p
        userVolBuf[userHeadIdx] = vol
        userMatchBuf[userHeadIdx] = match
        userHeadIdx = (userHeadIdx + 1) % USER_TRAIL_MAX
        if (userTrailSize < USER_TRAIL_MAX) userTrailSize++
    }

    private fun extractPcmBands(pcm: ShortArray, positionMs: Long) {
        if (pcm.isEmpty()) return
        val total = pcm.size
        val centerSample = Math.floorMod(positionMs * (MelodyTemplate.RATE / 1000L), total.toLong()).toInt()
        val window = 640 // 80ms @ 8kHz
        val step = window / BANDS
        var lvlSum = 0f
        var bassSum = 0f
        for (b in 0 until BANDS) {
            var acc = 0.0
            var diffAcc = 0.0
            var prev = 0.0
            val base = centerSample - window / 2 + b * step
            for (k in 0 until step) {
                val idx = Math.floorMod(base + k, total)
                val v = pcm[idx] / 32768.0
                acc += v * v
                if (k > 0) diffAcc += abs(v - prev)
                prev = v
            }
            val rms = sqrt(acc / step).toFloat()
            val flux = (diffAcc / step).toFloat()
            // Blend RMS and local spectral flux so different sub-windows carry varied transient energy
            val energy = (rms * 2.4f + flux * 1.1f).coerceIn(0f, 1f)
            rawBands[b] = maxOf(energy, rawBands[b] * 0.82f)
            lvlSum += rawBands[b]
            if (b < 6) bassSum += rawBands[b]
        }
        latestLvl = lvlSum / BANDS
        latestBass = bassSum / 6f
    }

    private fun synthesizeFallbackMusic(t: Float) {
        val beatPos = t / 0.6f
        val bi = floor(beatPos).toInt()
        val ph = beatPos - bi
        val kick = exp(-ph * 7.5f)
        val sec = when (val bar = Math.floorMod(bi, 32)) {
            in 0..7 -> 0.22f
            in 8..15 -> 0.22f + (bar - 8) / 8f * 0.78f
            else -> 1f
        }
        var sum = 0f
        var bass = 0f
        for (i in 0 until BANDS) {
            val v = ((0.14f + 0.55f * kick * (1f - i / (BANDS * 1.2f))) * sec +
                0.28f * sec * (0.5f + 0.5f * sin(t * 2.7f + i * 0.65f))).coerceIn(0f, 1f)
            rawBands[i] = maxOf(v, rawBands[i] * 0.84f)
            sum += rawBands[i]
            if (i < 6) bass += rawBands[i]
        }
        latestLvl = sum / BANDS
        latestBass = bass / 6f
        targetPitchNow = (0.45f * sin(t * 1.4f) + 0.22f * sin(t * 2.9f)).coerceIn(-0.75f, 0.75f)
        val tLead = t + LEAD_SEC
        targetPitchLead = (0.45f * sin(tLead * 1.4f) + 0.22f * sin(tLead * 2.9f)).coerceIn(-0.75f, 0.75f)
    }

    companion object {
        const val BARS = 40
        const val BANDS = 40
        const val TRAIL_STEP_SEC = 0.022f
        const val LEAD_SEC = 1.0f
        const val LEAD_MS = 1000L
        const val LEAD_STEPS = 45 // 45 * 0.022s = 0.99s ≈ 1.0s
        const val ORIG_TRAIL_MAX = 220
        const val USER_TRAIL_MAX = 96
        private const val PITCH_SCALE = 0.72f // ±1 octave ≈ ±0.72 within [-1, 1]

        internal fun computeMedianLog2Hz(pitches: FloatArray): Float {
            val voiced = pitches.filter { it in 65f..1000f }.map { log2(it) }.sorted()
            if (voiced.isEmpty()) return log2(220f)
            return voiced[voiced.size / 2]
        }

        internal fun sampleNormalizedPitch(pitches: FloatArray, positionMs: Long, medianLog2: Float): Float {
            if (pitches.isEmpty()) return 0f
            val frameMs = (MelodyTemplate.FRAME * 1000f) / MelodyTemplate.RATE // 40ms
            val totalMs = pitches.size * frameMs
            val wrappedMs = ((positionMs.toFloat() % totalMs) + totalMs) % totalMs
            val fIdx = wrappedMs / frameMs
            val i0 = floor(fIdx).toInt().coerceIn(0, pitches.size - 1)
            val i1 = (i0 + 1) % pitches.size
            val frac = fIdx - i0
            val p0 = pitches[i0]
            val p1 = pitches[i1]
            val hz = when {
                p0 > 0f && p1 > 0f -> p0 + (p1 - p0) * frac
                p0 > 0f -> p0
                p1 > 0f -> p1
                else -> return 0f
            }
            return ((log2(hz) - medianLog2) * PITCH_SCALE).coerceIn(-0.85f, 0.85f)
        }

        internal fun estimatePitchHz(block: ShortArray, sampleRate: Int): Float {
            val minLag = (sampleRate / 580).coerceAtLeast(1)
            val maxLag = minOf(block.size / 2, sampleRate / 85)
            if (maxLag <= minLag) return 0f
            var mean = 0.0
            for (s in block) mean += s
            mean /= block.size
            var bestLag = -1
            var bestCorr = 0.0
            var lag = minLag
            while (lag <= maxLag) {
                var c = 0.0
                var pairs = 0
                var i = 0
                val limit = block.size - lag
                while (i < limit) {
                    c += (block[i] - mean) * (block[i + lag] - mean)
                    pairs++
                    i += 2
                }
                val normCorr = if (pairs > 0) c / pairs else 0.0
                if (normCorr > bestCorr) {
                    bestCorr = normCorr
                    bestLag = lag
                }
                lag += 2
            }
            return if (bestLag > 0 && bestCorr > 0.0) sampleRate.toFloat() / bestLag else 0f
        }
    }
}
