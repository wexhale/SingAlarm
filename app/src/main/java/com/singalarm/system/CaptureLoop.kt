package com.singalarm.system

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.singalarm.audio.AudioCaptureSource
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class SingingSettings(val volume: Int, val pitch: Int) {
    companion object {
        const val VOLUME = "singVolumeV2"
        const val PITCH = "singPitchV2"
        fun read(get: (String, Int) -> Int) =
            SingingSettings(get(VOLUME, 0).coerceIn(0, 100), get(PITCH, 35).coerceIn(0, 100))
    }
}

internal data class CaptureAnchor(val generation: Long, val firstSample: Long, val clipMs: Double,
                                  val endsPrevious: Boolean)

internal class CaptureTimeline(private val durationMs: Long) {
    private var generation = -1L
    private var origin = 0L
    private var samples = 0L
    private var disconnected = true

    fun interrupt() { disconnected = true }

    fun block(position: Long, count: Int): CaptureAnchor {
        val expected = origin + samples / 16.0
        val wrapped = !disconnected && position < expected - 100 &&
            position < 100 && kotlin.math.abs(expected - durationMs - position) <= 100
        if (disconnected || wrapped || kotlin.math.abs(position - expected) > 100) {
            generation++
            samples = 0
            origin = position
            disconnected = false
        }
        return CaptureAnchor(generation, samples, origin + samples / 16.0, wrapped).also {
            samples += count
        }
    }
}

internal object AudioCaptureCoordinator {
    private val permit = Semaphore(1, true)
    fun withOwnership(work: () -> Unit) {
        permit.acquire()
        try { work() } finally { permit.release() }
    }
    fun awaitRelease(timeoutMs: Long): Boolean {
        if (!permit.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) return false
        permit.release()
        return true
    }
}

internal fun canCapture(visible: Boolean, singing: Boolean, silent: Boolean, started: Boolean,
                        templateAvailable: Boolean, completed: Boolean, hasMicPerm: Boolean) =
    visible && singing && !silent && started && templateAvailable && !completed && hasMicPerm

internal class Microphone(rate: Int) : AudioCaptureSource {
    private val channel = AudioFormat.CHANNEL_IN_MONO
    private val encoding = AudioFormat.ENCODING_PCM_16BIT
    private val minBufferSize = AudioRecord.getMinBufferSize(rate, channel, encoding)
    init { require(minBufferSize > 0) }
    private val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel,
        encoding, maxOf(4096, minBufferSize))
    override fun start(): Boolean {
        if (record.state != AudioRecord.STATE_INITIALIZED) return false
        record.startRecording()
        return record.recordingState == AudioRecord.RECORDSTATE_RECORDING
    }
    override fun read(buffer: ShortArray, offset: Int, size: Int) =
        record.read(buffer, offset, size, AudioRecord.READ_BLOCKING)
    override fun stop() = record.stop()
    override fun release() = record.release()
}

internal class CaptureLoop(private val source: () -> AudioCaptureSource) {
    @Volatile private var stopped = false
    private val lock = Any()
    private var active: AudioCaptureSource? = null

    fun requestStop() {
        stopped = true
        // HAL calls may stall. Serialize stop with start/release off the UI thread.
        thread(name = "SingAlarmStop") {
            synchronized(lock) { runCatching { active?.stop() } }
        }
    }

    fun start(onBlock: (ShortArray) -> Boolean, onFailure: () -> Unit, afterRelease: () -> Unit) =
        thread(name = "SingAlarmCapture") {
            try {
                AudioCaptureCoordinator.withOwnership {
                    if (stopped) return@withOwnership
                    val mic = source()
                    try {
                        synchronized(lock) {
                            if (stopped) return@withOwnership
                            active = mic
                            check(mic.start())
                        }
                        val buffer = ShortArray(640)
                        while (!stopped) {
                            val count = mic.read(buffer, 0, buffer.size)
                            if (stopped) break
                            check(count > 0)
                            if (!onBlock(buffer.copyOf(count))) break
                        }
                    } finally {
                        synchronized(lock) {
                            active = null
                            runCatching { mic.stop() }
                            mic.release()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!stopped) onFailure()
            } finally { afterRelease() }
        }
}
