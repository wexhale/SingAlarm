package com.singalarm.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal fun shouldEmitWheelTick(nowMs: Long, lastTickMs: Long, minIntervalMs: Long = 35L) =
    lastTickMs == Long.MIN_VALUE || nowMs - lastTickMs >= minIntervalMs

internal fun synthesizeClockTickPcm(sampleRate: Int = 44100): ShortArray =
    ShortArray(sampleRate / 50) { i ->
        val t = i.toDouble() / sampleRate
        val impact = 0.42 * sin(2 * PI * 5800 * t) * exp(-1800 * t)
        val resonance = 0.36 * sin(2 * PI * 1950 * t) * exp(-360 * t)
        ((impact + resonance) * Short.MAX_VALUE).toInt().toShort()
    }

internal fun buildMonoPcm16Wav(samples: ShortArray, sampleRate: Int = 44100): ByteArray {
    val size = samples.size * 2
    return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt(36 + size)
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1)
        putShort(1)
        putInt(sampleRate)
        putInt(sampleRate * 2)
        putShort(2)
        putShort(16)
        put("data".toByteArray())
        putInt(size)
        samples.forEach { putShort(it) }
    }.array()
}

internal object WheelTickPlayer {
    private var pool: SoundPool? = null
    @Volatile private var soundId = 0

    suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
        load(context.applicationContext)
    }

    @Synchronized
    private fun load(context: Context) {
        if (pool != null) return
        try {
            val file = File(context.cacheDir, "wheel_clock_tick_v1.wav")
            if (file.length() != 44L + 2 * (44100 / 50)) {
                file.writeBytes(buildMonoPcm16Wav(synthesizeClockTickPcm()))
            }
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val player = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build()
            pool = player
            player.setOnLoadCompleteListener { loaded, id, status ->
                synchronized(this) {
                    if (pool === loaded) {
                        if (status == 0) soundId = id else discard()
                    }
                }
            }
            if (player.load(file.absolutePath, 1) == 0) discard()
        } catch (_: Exception) {
            discard()
        }
    }

    private fun discard() {
        runCatching { pool?.release() }
        pool = null
        soundId = 0
    }

    fun play(context: Context) {
        if (soundId == 0) return
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                pool?.play(soundId, 0.6f, 0.6f, 0, 0, 1f)
            }
        }
    }
}
