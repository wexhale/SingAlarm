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
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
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

private class Mix(val rate: Int, duration: Int) {
    val samples = DoubleArray((rate.toLong() * duration / 1000).toInt())

    inline fun add(start: Int, duration: Int, voice: (Double, Double) -> Double) {
        val offset = (rate.toLong() * start / 1000).toInt()
        val count = (rate.toLong() * duration / 1000).toInt()
        for (i in 0 until min(count, samples.size - offset)) {
            samples[offset + i] += voice(i.toDouble() / rate, i.toDouble() / max(1, count - 1))
        }
    }

    fun ticks(count: Int, major: Double, minor: Double) = repeat(count) { index ->
        val high = index % 4 < 2
        val treble = if (high) 5600 else 4600
        val mid = if (high) 2050 else 1720
        val bass = if (high) 920 else 780
        val gain = if (index % 2 == 0) major else minor
        add(index * 250, 28) { t, _ ->
            gain * (.46 * sin(TAU * treble * t) * exp(-1650 * t) +
                .36 * sin(TAU * mid * t) * exp(-380 * t) + .18 * sin(TAU * bass * t) * exp(-220 * t))
        }
    }

    fun pulse(start: Int, duration: Int, freq: Double, gain: Double) = add(start, duration) { t, u ->
        val phase = TAU * freq * (1 + .025 * u) * t
        gain * sin(PI * u).pow(1.6) * (.65 * sin(phase) +
            .24 * sin(2 * phase) * (1 - .3 * u) + .11 * sin(3 * phase) * exp(-4.5 * t))
    }

    fun scan(start: Int, duration: Int, gain: Double) {
        var seed = 4242L
        var phase = 0.0
        var low = 0.0
        var previous = 0.0
        add(start, duration) { _, u ->
            seed = (1664525 * seed + 1013904223) and 0xffffffffL
            val noise = seed / 2147483648.0 - 1
            low += (.06 + .22 * u) * (noise - low)
            val air = low - previous
            previous = low * .88
            phase += TAU * 380 * (2500.0 / 380).pow(u) / rate
            val tone = .58 * sin(phase) + .22 * sin(phase * 1.5)
            (tone * .72 + air * .55) * u.pow(.7) * (1 - u).pow(.85) * 2.8 * gain
        }
    }

    fun flash(start: Int) {
        var phase = 0.0
        add(start, 420) { t, _ ->
            phase += TAU * (115 * exp(-7.5 * t) + 52) / rate
            val ping = .35 * sin(TAU * 1174.66 * t) * exp(-11 * t) +
                .22 * sin(TAU * 1760 * t) * exp(-15 * t) + .14 * sin(TAU * 2349.32 * t) * exp(-19 * t)
            (.55 * sin(phase) * exp(-6.5 * t) + ping) * min(1.0, t / .004) * .46
        }
    }

    fun logo(timing: BrandTiming) {
        val chord = listOf(293.66 to .22, 440.0 to .18, 659.25 to .16, 739.99 to .17, 880.0 to .14)
        chord.forEachIndexed { index, (freq, gain) ->
            add(timing.titleStart + index * 32, 1550) { t, _ ->
                val phase = TAU * freq * t
                val note = .62 * sin(phase) + .22 * sin(2 * phase) * exp(-1.8 * t) +
                    .10 * sin(3 * phase) * exp(-3.8 * t) + .06 * sin(4 * phase) * exp(-5.5 * t)
                note * min(1.0, t / .025) * exp(-2.1 * t) * gain
            }
        }
        val shine = (rate.toLong() * timing.titleEnd / 1000).toInt()
        listOf(1174.66, 1479.98, 1760.0, 2349.32).forEachIndexed { index, freq ->
            val offset = shine + (rate * index * .1125).toInt()
            repeat((rate * .48).toInt()) { i ->
                val t = i.toDouble() / rate
                samples[offset + i] += sin(TAU * freq * t) * min(1.0, t / .015) *
                    exp(-5.8 * t) * .18 * (.85 - .1 * index)
            }
        }
    }

    fun render(): ShortArray {
        val dry = samples.copyOf()
        for ((ms, gain) in listOf(31 to .36, 59 to .28, 97 to .22, 143 to .16, 211 to .11)) {
            val delay = rate * ms / 1000
            for (i in delay until samples.size) samples[i] += dry[i - delay] * gain * .25
        }
        val fade = rate * 120 / 1000
        for (i in 0 until fade) samples[samples.lastIndex - i] *= (i.toDouble() / fade).pow(1.4)
        val peak = samples.maxOfOrNull { abs(it) } ?: 0.0
        val scale = if (peak > 1e-6) .82 / peak else 1.0
        val outputGain = 32767 / tanh(1.15)
        return ShortArray(samples.size) { (tanh(samples[it] * scale * 1.15) * outputGain).roundToInt().toShort() }
    }
}

internal fun synthesizeLaunchSoundPcm(style: LaunchStyle, sampleRate: Int = RATE): ShortArray {
    require(sampleRate > 0)
    val timing = BrandTiming(style)
    return with(Mix(sampleRate, timing.duration)) {
        when (style) {
            LaunchStyle.Ring -> {
                ticks(8, .40, .16)
                pulse(180, 420, 440.0, .14)
                pulse(760, 460, 587.33, .18)
                pulse(1380, 520, 739.99, .23)
            }
            LaunchStyle.Together -> {
                ticks(6, .38, .15)
                pulse(140, 360, 440.0, .15)
                pulse(620, 380, 587.33, .19)
                pulse(1080, 400, 739.99, .23)
                scan(style.drawEnd, style.flashStart - style.drawEnd, .36)
            }
            LaunchStyle.Sequential -> {
                ticks(5, .44, .20)
                pulse(1180, 420, 440.0, .16)
                pulse(1720, 440, 587.33, .20)
                pulse(2220, 460, 739.99, .25)
                scan(style.drawEnd, style.flashStart - style.drawEnd, .38)
            }
        }
        flash(style.flashStart)
        logo(timing)
        render()
    }
}
