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
        val offset = frame(start)
        val count = frame(duration.toDouble())
        val theta = (pan + 1) * PI / 4
        val gainL = cos(theta) / cos(PI / 4)
        val gainR = sin(theta) / cos(PI / 4)
        for (i in 0 until count) {
            val sample = voice(i.toDouble() / rate, i.toDouble() / max(1, count - 1))
            left[offset + i] += sample * gainL
            right[offset + i] += sample * gainR
        }
    }

    fun tick(start: Int, gain: Double, brightness: Double) {
        val noise = Noise(701)
        val high = 6200 * (.92 + .14 * brightness)
        val mid = 2350 * (.94 + .10 * brightness)
        add(start.toDouble(), 42) { t, _ ->
            val strike = .48 * sin(TAU * high * t) * exp(-1500 * t) +
                .34 * sin(TAU * mid * t) * exp(-340 * t) +
                .22 * sin(TAU * 980 * t) * exp(-210 * t) + .18 * noise.next() * exp(-1900 * t)
            val stop = t - .0042
            val click = if (stop < 0) 0.0 else
                .28 * sin(TAU * (high * 1.12) * stop) * exp(-1700 * stop) +
                    .20 * sin(TAU * (mid * 1.18) * stop) * exp(-420 * stop)
            tanh((strike + click) * 1.45) / tanh(1.45) * gain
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

    fun logo(flash: Int, timing: BrandTiming) {
        val noise = Noise(314)
        var phase = 0.0
        add(flash.toDouble(), 320) { t, _ ->
            phase += TAU * (130 * exp(-12 * t) + 58) / rate
            val sub = .48 * sin(phase) * exp(-8.5 * t)
            val snap = .42 * sin(TAU * 4600 * t) * exp(-1200 * t) +
                .30 * sin(TAU * 1850 * t) * exp(-320 * t) + .16 * noise.next() * exp(-1600 * t)
            val lock = t - .022
            val click = if (lock >= 0) .32 * sin(TAU * 3100 * lock) * exp(-520 * lock) else 0.0
            tanh((sub + snap + click) * 1.35) / tanh(1.35) * min(1.0, t / .002) * 1.14
        }
        val chord = listOf(329.63 to .077, 493.88 to .070, 739.99 to .060, 830.61 to .049, 987.77 to .049)
        chord.forEachIndexed { index, (freq, gain) ->
            add(timing.titleStart + index * 24.0, 1450) { t, _ ->
                val modulation = 1.4 * exp(-6 * t) + .15
                val note = sin(TAU * freq * t + modulation * sin(TAU * freq * 2 * t)) +
                    .18 * sin(TAU * freq * 3 * t) * exp(-5 * t)
                note * min(1.0, t / .012) * exp(-2.4 * t) * gain
            }
        }
        val shimmer = listOf(1318.51 to -.62, 1661.22 to -.20, 1975.53 to .20, 2637.02 to .62)
        shimmer.forEachIndexed { index, (freq, pan) ->
            add(timing.titleEnd + index * 112.5, 420, pan) { t, _ ->
                sin(TAU * freq * t) * min(1.0, t / .008) * exp(-7.5 * t) * .055 * (.9 - .1 * index)
            }
        }
    }

    private fun finishChannel(channel: DoubleArray, delays: DoubleArray) {
        val dry = channel.copyOf()
        val gains = doubleArrayOf(.34, .28, .22, .16, .10)
        delays.forEachIndexed { index, seconds ->
            val delay = (rate * seconds).toInt()
            val gain = gains[index] * .20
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
        val denominator = tanh(1.18)
        fun encode(sample: Double) = round(tanh(sample * scale * 1.18) / denominator * 32767).toInt().toShort()
        val pcm = ShortArray(left.size * 2)
        for (i in left.indices) {
            pcm[2 * i] = encode(left[i])
            pcm[2 * i + 1] = encode(right[i])
        }
        return pcm
    }
}

internal fun synthesizeLaunchSoundPcm(style: LaunchStyle, sampleRate: Int = RATE): ShortArray {
    require(sampleRate > 0)
    val timing = BrandTiming(style)
    return with(Mix(sampleRate, timing.duration)) {
        if (style == LaunchStyle.Sequential) {
            tick(500, 1.65, 1.0)
            servo()
        } else {
            val ring = style == LaunchStyle.Ring
            if (ring) tick(177, .78, .75)
            tick(if (ring) 807 else 605, 1.35, .92)
            tick(if (ring) 1599 else 1199, 1.95, 1.10)
        }
        if (style != LaunchStyle.Ring) whoosh(style.drawEnd)
        logo(style.flashStart, timing)
        render()
    }
}
