package com.singalarm.ui.brand

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.*

private const val RATE = 44100
private const val TAU = 2 * PI
private val cache = mutableMapOf<LaunchStyle, ShortArray>()

internal class LaunchSoundPlayer(private val context: Context) {
    private var track: AudioTrack? = null
    private var closed = false

    private fun audible() = context.getSystemService(AudioManager::class.java)?.ringerMode ==
        AudioManager.RINGER_MODE_NORMAL

    fun prepare(style: LaunchStyle) {
        runCatching {
            if (!audible()) return
            val pcm = synchronized(cache) { cache.getOrPut(style) { synthesizeLaunchSoundPcm(style) } }
            synchronized(this) {
                if (closed) return
                val audio = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                track = audio
                check(audio.write(pcm, 0, pcm.size) == pcm.size)
            }
        }.onFailure { stopAndRelease() }
    }

    @Synchronized fun play() {
        runCatching { if (audible()) track?.play() }.onFailure { stopAndRelease() }
    }

    @Synchronized fun stopAndRelease() {
        closed = true
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
    }
}

private class Noise(private var state: Long) {
    fun next(): Double {
        state = (1664525 * state + 1013904223) and 0xffffffffL
        return state / 2147483648.0 - 1
    }
}

private class Mix(val rate: Int, duration: Int) {
    private val left = DoubleArray((rate.toLong() * duration / 1000).toInt())
    private val right = DoubleArray(left.size)
    private fun frame(ms: Double) = (rate * ms / 1000).toInt()

    private inline fun add(start: Double, duration: Int, pan: Double = 0.0, voice: (Double, Double) -> Double) {
        val offset = frame(start).coerceAtLeast(0)
        val count = frame(duration.toDouble())
        val end = min(count, left.size - offset)
        if (end <= 0) return
        val theta = (pan + 1) * PI / 4
        val gainL = cos(theta) / cos(PI / 4)
        val gainR = sin(theta) / cos(PI / 4)
        for (i in 0 until end) {
            val sample = voice(i.toDouble() / rate, i.toDouble() / max(1, count - 1))
            left[offset + i] += sample * gainL
            right[offset + i] += sample * gainR
        }
    }

    fun tick(start: Int, gain: Double, brightness: Double) {
        val noise = Noise(701)
        val high = 6200 * (.92 + .14 * brightness)
        val mid = 2350 * (.94 + .10 * brightness)
        add(start.toDouble(), 46) { t, _ ->
            val strike = .50 * sin(TAU * high * t) * exp(-1200 * t) +
                .44 * sin(TAU * mid * t) * exp(-240 * t) +
                .30 * sin(TAU * 980 * t) * exp(-150 * t) + .20 * noise.next() * exp(-1600 * t)
            val stop = t - .0042
            val click = if (stop < 0) 0.0 else
                .30 * sin(TAU * (high * 1.12) * stop) * exp(-1400 * stop) +
                    .26 * sin(TAU * (mid * 1.18) * stop) * exp(-310 * stop)
            tanh((strike + click) * 2.35) / tanh(2.35) * gain
        }
    }

    fun servo() {
        var phase = 0.0
        add(1100.0, 1600) { t, u ->
            phase += TAU * (135 * (360.0 / 135).pow(u)) / rate
            val hum = .55 * sin(phase) + .28 * sin(phase * 2) + .16 * sin(phase * 3) + .09 * sin(phase * 5)
            val rotor = .72 + .28 * sin(TAU * (12 + 18 * u) * t)
            hum * rotor * sin(PI * u).pow(.75) * (.30 + .70 * u) * .46 * .55
        }
        for ((offset, gain, freq) in listOf(Triple(141, .52, 420), Triple(646, .78, 580), Triple(1279, 1.0, 780))) {
            val start = frame(1100.0) + frame(offset.toDouble())
            repeat((rate * .18).toInt()) { i ->
                val t = i.toDouble() / rate
                val clang = sin(TAU * freq * t + 2.2 * exp(-22 * t) * sin(TAU * freq * 1.414 * t))
                val sample = clang * min(1.0, t / .003) * exp(-16 * t) * gain * .46 * .78
                left[start + i] += sample
                right[start + i] += sample
            }
        }
    }

    fun whoosh(start: Int) {
        val pressureNoise = Noise(8181)
        val airNoise = Noise(9292)
        var pink = 0.0
        var rumble = 0.0
        var band = 0.0
        var low = 0.0
        var highAir = 0.0
        var previousAir = 0.0
        var phase = 0.0
        val scanRatio = 280.0 / 410
        val mono = DoubleArray(frame(410.0))
        val offset = frame(start.toDouble())
        for (i in mono.indices) {
            val u = i.toDouble() / max(1, mono.lastIndex)
            val envelope: Double
            val sweep: Double
            if (u <= scanRatio) {
                val scan = u / scanRatio
                envelope = sin(PI * scan.pow(.85)).pow(1.15)
                sweep = sin(PI * scan).pow(1.4)
            } else {
                val remaining = 1 - (u - scanRatio) / (1 - scanRatio)
                envelope = .16 * remaining.pow(2.2)
                sweep = .08 * remaining.pow(2)
            }
            phase += TAU * (78 + 58 * sweep - 18 * u) / rate
            val body = sin(phase) * (.55 + .45 * sweep)
            pink = .94 * pink + .06 * pressureNoise.next()
            rumble += .045 * (pink - rumble)
            val air = airNoise.next()
            val coefficient = min(.82, 2 * sin(PI * (260 + 3150 * sweep.pow(1.25)) / rate))
            band += coefficient * (air - low - .72 * band)
            low += coefficient * band
            highAir += (.22 + .30 * sweep) * (air - highAir)
            val sheen = highAir - previousAir
            previousAir = highAir * .86
            mono[i] = (.52 * body * envelope + 1.35 * rumble * envelope +
                .62 * band * (.25 + .75 * envelope) + .24 * sheen * sweep.pow(1.3)) * .235

            val s = u.pow(.82)
            val pan = -1 + 2 * (3 * s * s - 2 * s * s * s)
            val theta = (pan + 1) * PI / 4
            val delayL = (max(0.0, pan) * 20).toInt()
            val delayR = (max(0.0, -pan) * 20).toInt()
            if (i >= delayL) left[offset + i] += mono[i - delayL] * cos(theta) * 1.38
            if (i >= delayR) right[offset + i] += mono[i - delayR] * sin(theta) * 1.38
        }
    }

    fun logo(timing: BrandTiming) {
        // S3: Warm wooden flute / kalimba 3-note "Sing · a · larm" motif (G#5 -> G#5 -> F#5)
        val notes = listOf(
            MotifNote(0.0, 830.61, 360, .80, -.10, 6.4),
            MotifNote(310.0, 830.61, 240, .78, .04, 6.4),
            MotifNote(470.0, 739.99, 1320, 1.00, .10, 1.95),
        )
        notes.forEachIndexed { idx, note ->
            val noise = Noise(811L + idx * 53L)
            var bp = 0.0
            var lp = 0.0
            val c = min(.65, 2 * sin(PI * (note.freq * 1.1) / rate))
            add(timing.titleStart + note.offsetMs, note.durationMs, note.pan) { t, _ ->
                val attack = min(1.0, t / .006).pow(.7)
                val n = noise.next()
                bp += c * (n - lp - .30 * bp)
                lp += c * bp
                val puff = bp * .055 * exp(-18 * t)
                val wood = .78 * sin(TAU * note.freq * t) * exp(-note.decay * t) +
                    .11 * sin(TAU * (note.freq * .5) * t) * exp(-9 * t) +
                    .11 * sin(TAU * (note.freq * 2) * t) * exp(-(note.decay * 2.2) * t) +
                    puff
                wood * attack * note.gain * .64
            }
        }
    }

    private fun finishChannel(channel: DoubleArray, delays: DoubleArray) {
        val dry = channel.copyOf()
        val gains = doubleArrayOf(.34, .28, .22, .16, .10)
        delays.forEachIndexed { index, seconds ->
            val delay = (rate * seconds).toInt()
            val gain = gains[index] * .16
            for (i in delay until channel.size) channel[i] += dry[i - delay] * gain
        }
        val fade = (rate * .11).toInt()
        for (i in 0 until fade) channel[channel.lastIndex - i] *= (i.toDouble() / fade).pow(1.4)
    }

    fun render(): ShortArray {
        finishChannel(left, doubleArrayOf(.017, .037, .067, .109, .163))
        finishChannel(right, doubleArrayOf(.019, .041, .071, .113, .167))
        val peak = max(left.maxOf { abs(it) }, right.maxOf { abs(it) })
        val scale = if (peak > 1e-6) .88 / peak else 1.0
        val denominator = tanh(1.12)
        fun encode(sample: Double) = round(tanh(sample * scale * 1.12) / denominator * 32767).toInt().toShort()
        val pcm = ShortArray(left.size * 2)
        for (i in left.indices) {
            pcm[2 * i] = encode(left[i])
            pcm[2 * i + 1] = encode(right[i])
        }
        return pcm
    }
}

private data class MotifNote(
    val offsetMs: Double,
    val freq: Double,
    val durationMs: Int,
    val gain: Double,
    val pan: Double,
    val decay: Double,
)

internal fun synthesizeLaunchSoundPcm(style: LaunchStyle, sampleRate: Int = RATE): ShortArray {
    require(sampleRate > 0)
    val timing = BrandTiming(style)
    return with(Mix(sampleRate, timing.duration)) {
        when (style) {
            LaunchStyle.Ring -> {
                tick(500, 1.65, 1.0)
                tick(1500, 1.65, 1.0)
                tick(2500, 1.65, 1.0)
            }
            LaunchStyle.Together -> {
                tick(605, 1.65, 1.0)
                whoosh(style.drawEnd)
            }
            LaunchStyle.Sequential -> {
                tick(500, 1.65, 1.0)
                servo()
                whoosh(style.drawEnd)
            }
        }
        logo(timing)
        render()
    }
}
