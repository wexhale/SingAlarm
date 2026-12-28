package com.singalarm.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tanh

private const val SWEEP_SAMPLE_RATE = 44100
private const val SWEEP_TAU = 2.0 * PI

private class SweepLcg(private var state: Long) {
    fun next(): Double {
        state = (1664525L * state + 1013904223L) and 0xffffffffL
        return state / 2147483648.0 - 1.0
    }
}

/**
 * 合成主题切换「赛博光波」立体声 PCM（随扫过方向移动声像）。
 */
internal fun synthesizeThemeSweepPcm(
    reverse: Boolean,
    durationMs: Int = THEME_SWEEP_DURATION_MS,
    sampleRate: Int = SWEEP_SAMPLE_RATE
): ShortArray {
    require(durationMs > 0 && sampleRate > 0)
    val totalFrames = (sampleRate.toLong() * durationMs / 1000L).toInt().coerceAtLeast(1)
    val left = DoubleArray(totalFrames)
    val right = DoubleArray(totalFrames)

    fun addStereo(i: Int, sample: Double, pan: Double) {
        val clampedPan = pan.coerceIn(-1.0, 1.0)
        val theta = (clampedPan + 1.0) * PI / 4.0
        left[i] += sample * cos(theta)
        right[i] += sample * sin(theta)
    }

    val dir = if (reverse) -1.0 else 1.0
    val noise = SweepLcg(5151L)
    var low = 0.0
    var band = 0.0
    var subPhase = 0.0
    var shimmerPhase1 = 0.0
    var shimmerPhase2 = 0.0
    for (i in 0 until totalFrames) {
        val u = i.toDouble() / max(1, totalFrames - 1)
        val t = i.toDouble() / sampleRate
        val env = sin(PI * u.pow(0.82)).pow(1.1) * min(1.0, t / 0.025)
        val pan = dir * (-0.88 + 1.76 * (3.0 * u * u - 2.0 * u * u * u))

        // Soft low-end kinetic launch
        val subFreq = if (!reverse) 95.0 + 135.0 * u.pow(0.9) else 220.0 - 115.0 * u.pow(0.9)
        subPhase += SWEEP_TAU * subFreq / sampleRate
        val sub = sin(subPhase) * exp(-2.6 * u) * 0.34

        // Resonant bandpass air whoosh
        val raw = noise.next()
        val cutoff = 320.0 + 3400.0 * sin(PI * u).pow(1.35)
        val f = min(0.80, 2.0 * sin(PI * cutoff / sampleRate))
        band += f * (raw - low - 0.58 * band)
        low += f * band
        val air = band * 0.52 * env

        // Cyber harmonic shimmer sweeping with the wave
        val h1Freq = if (!reverse) 440.0 * 2.0.pow(u * 0.75) else 740.0 * 2.0.pow(-u * 0.65)
        val h2Freq = h1Freq * 1.498 // perfect fifth
        shimmerPhase1 += SWEEP_TAU * h1Freq / sampleRate
        shimmerPhase2 += SWEEP_TAU * h2Freq / sampleRate
        val shimmer = (0.18 * sin(shimmerPhase1) + 0.10 * sin(shimmerPhase2)) *
            sin(PI * u).pow(1.4) * (0.78 + 0.22 * sin(SWEEP_TAU * 14.0 * t))

        addStereo(i, (sub + air + shimmer) * 0.72, pan)
    }
    // Crisp crystalline settle chime near the end
    val settleStart = (totalFrames * 0.76).toInt()
    val settleLen = totalFrames - settleStart
    val settlePan = dir * 0.62
    for (j in 0 until settleLen) {
        val ts = j.toDouble() / sampleRate
        val att = min(1.0, ts / 0.006)
        val chime = (0.20 * sin(SWEEP_TAU * 1174.66 * ts) * exp(-12.0 * ts) +
            0.12 * sin(SWEEP_TAU * 1760.0 * ts) * exp(-16.0 * ts)) * att
        addStereo(settleStart + j, chime, settlePan)
    }

    // Gentle stereo tail fade-out and soft-clip normalization
    val fadeFrames = (sampleRate * 0.05).toInt().coerceAtMost(totalFrames)
    for (i in 0 until fadeFrames) {
        val g = (i.toDouble() / fadeFrames).pow(1.5)
        left[totalFrames - 1 - i] *= g
        right[totalFrames - 1 - i] *= g
    }

    var peak = 1e-6
    for (i in 0 until totalFrames) {
        peak = max(peak, max(abs(left[i]), abs(right[i])))
    }
    val scale = 0.72 / peak
    val normDenom = tanh(1.15)
    val pcm = ShortArray(totalFrames * 2)
    for (i in 0 until totalFrames) {
        pcm[2 * i] = round(tanh(left[i] * scale * 1.15) / normDenom * 32767.0).toInt().toShort()
        pcm[2 * i + 1] = round(tanh(right[i] * scale * 1.15) / normDenom * 32767.0).toInt().toShort()
    }
    return pcm
}

internal object ThemeSweepSoundPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = mutableMapOf<Boolean, ShortArray>()
    private var activeTrack: AudioTrack? = null

    fun play(context: Context, reverse: Boolean, durationMs: Int = THEME_SWEEP_DURATION_MS) {
        scope.launch {
            runCatching {
                val pcm = synchronized(cache) {
                    cache.getOrPut(reverse) {
                        synthesizeThemeSweepPcm(reverse = reverse, durationMs = durationMs)
                    }
                }
                val audio = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SWEEP_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
                check(audio.write(pcm, 0, pcm.size) == pcm.size)
                synchronized(this@ThemeSweepSoundPlayer) {
                    releaseActiveLocked()
                    activeTrack = audio
                }
                audio.play()
            }
        }
    }

    @Synchronized
    fun stop() {
        releaseActiveLocked()
    }

    private fun releaseActiveLocked() {
        activeTrack?.let { old ->
            runCatching { old.stop() }
            runCatching { old.release() }
        }
        activeTrack = null
    }
}
