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
import kotlin.math.pow
import kotlin.math.sin

internal const val SLIDER_SFX_THROTTLE_MS = 45L

internal fun shouldEmitWheelTick(nowMs: Long, lastTickMs: Long, minIntervalMs: Long = 35L) =
    lastTickMs == Long.MIN_VALUE || nowMs - lastTickMs >= minIntervalMs

internal fun recognitionDurationRate(seconds: Int): Float {
    val clamped = seconds.coerceIn(SettingsRanges.durationSeconds)
    val frac = (clamped - SettingsRanges.durationSeconds.first).toFloat() /
        (SettingsRanges.durationSeconds.last - SettingsRanges.durationSeconds.first).toFloat()
    return 0.92f + 0.22f * frac
}

internal fun recognitionVolumeGain(volume: Int): Float {
    val frac = volume.coerceIn(SettingsRanges.percent) / 100f
    return 0.15f + 0.75f * frac.pow(0.85f)
}

internal fun recognitionVolumeRate(volume: Int): Float {
    val frac = volume.coerceIn(SettingsRanges.percent) / 100f
    return 0.88f + 0.24f * frac
}

internal fun recognitionPitchRate(pitch: Int): Float {
    val frac = pitch.coerceIn(SettingsRanges.percent) / 100f
    return 0.75f * 2f.pow(frac)
}

internal fun pitchModeBucket(pitch: Int): Int = when (pitch.coerceIn(SettingsRanges.percent)) {
    0 -> 0
    in 1..30 -> 1
    in 31..60 -> 2
    100 -> 4
    else -> 3
}

private val WEEKDAY_SCALE_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11)

internal fun weekdayScaleRate(displaySlot: Int, selected: Boolean): Float {
    val semitones = WEEKDAY_SCALE_SEMITONES[displaySlot.coerceIn(0, WEEKDAY_SCALE_SEMITONES.lastIndex)]
    val base = 0.90f * 2f.pow(semitones / 12f)
    return if (selected) base else base * 0.84f
}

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

internal fun synthesizeSoftSelectPcm(sampleRate: Int = 44100): ShortArray =
    ShortArray((sampleRate * 0.036).toInt()) { i ->
        val t = i.toDouble() / sampleRate
        val attack = (t / 0.003).coerceAtMost(1.0)
        val body = 0.34 * sin(2 * PI * 880 * t) * exp(-140 * t)
        val overtone = 0.16 * sin(2 * PI * 1320 * t) * exp(-210 * t)
        ((body + overtone) * attack * Short.MAX_VALUE).toInt().toShort()
    }

/** 机械发条棘轮音效：9 声连贯金属“咔哒”随发条张力微升调，结尾一声清脆卡扣锁止（约 640ms，匹配 360° 慢转节奏）。 */
internal fun synthesizeWindUpPcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.64).toInt()
    val clickTimes = doubleArrayOf(0.015, 0.072, 0.132, 0.195, 0.262, 0.334, 0.412, 0.496, 0.580)
    val buffer = DoubleArray(totalSamples)
    clickTimes.forEachIndexed { idx, startSec ->
        val progress = idx.toDouble() / (clickTimes.size - 1)
        val isFinal = idx == clickTimes.lastIndex
        val toothFreq = 4000.0 + 1350.0 * progress
        val bodyFreq = 1520.0 + 560.0 * progress
        val gain = if (isFinal) 1.05 else (0.70 + 0.20 * progress)
        val startSample = (startSec * sampleRate).toInt()
        val clickLen = ((if (isFinal) 0.056 else 0.036) * sampleRate).toInt()
        for (j in 0 until clickLen) {
            val pos = startSample + j
            if (pos >= totalSamples) break
            val dt = j.toDouble() / sampleRate
            val envAttack = (dt / 0.0008).coerceAtMost(1.0)
            val impact = 0.44 * sin(2 * PI * toothFreq * dt) * exp(-1350.0 * dt)
            val resonance = 0.34 * sin(2 * PI * bodyFreq * dt) * exp((if (isFinal) -170.0 else -290.0) * dt)
            val springRing = if (isFinal) 0.18 * sin(2 * PI * 2850.0 * dt) * exp(-130.0 * dt) else 0.0
            buffer[pos] += (impact + resonance + springRing) * envAttack * gain
        }
    }
    return ShortArray(totalSamples) { i ->
        (buffer[i].coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

/** 时长滑块常规滴答：清脆表盘节拍声（约 22ms）。 */
internal fun synthesizeDurationTickPcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.022).toInt()
    return ShortArray(totalSamples) { i ->
        val t = i.toDouble() / sampleRate
        val attack = (t / 0.0006).coerceAtMost(1.0)
        val click = 0.40 * sin(2 * PI * 4200.0 * t) * exp(-1500.0 * t)
        val body = 0.34 * sin(2 * PI * 1480.0 * t) * exp(-320.0 * t)
        (((click + body) * attack).coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

/** 时长磁吸刻度落位音（10s / 30s / 60s）：金属定位咔嗒 + 清亮双层铃音（约 56ms）。 */
internal fun synthesizeDurationSnapPcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.056).toInt()
    val bellStart = (sampleRate * 0.010).toInt()
    return ShortArray(totalSamples) { i ->
        val t = i.toDouble() / sampleRate
        val detentAttack = (t / 0.0006).coerceAtMost(1.0)
        val detent = (0.36 * sin(2 * PI * 4800.0 * t) * exp(-1400.0 * t) +
            0.22 * sin(2 * PI * 1650.0 * t) * exp(-360.0 * t)) * detentAttack
        val bell = if (i >= bellStart) {
            val tb = (i - bellStart).toDouble() / sampleRate
            val bellAttack = (tb / 0.0018).coerceAtMost(1.0)
            (0.34 * sin(2 * PI * 1760.0 * tb) * exp(-85.0 * tb) +
                0.18 * sin(2 * PI * 2640.0 * tb) * exp(-125.0 * tb)) * bellAttack
        } else 0.0
        ((detent + bell).coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

/** 音量门槛声压脉冲：温润低中频鼓膜触感（约 48ms，配合动态增益体现响度变化）。 */
internal fun synthesizeVolumePulsePcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.048).toInt()
    var phase = 0.0
    var overtonePhase = 0.0
    return ShortArray(totalSamples) { i ->
        val t = i.toDouble() / sampleRate
        val freq = 240.0 + 70.0 * exp(-90.0 * t)
        phase += 2 * PI * freq / sampleRate
        overtonePhase += 2 * PI * (freq * 2.0) / sampleRate
        val attack = (t / 0.003).coerceAtMost(1.0)
        val env = exp(-72.0 * t)
        val sample = (0.58 * sin(phase) + 0.22 * sin(overtonePhase) * exp(-120.0 * t)) * attack * env
        (sample.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

/** 音调连续微调乐音：清透音叉/拨弦基音（A4 = 440Hz，约 64ms，通过播放速率映射到平滑音阶）。 */
internal fun synthesizePitchTonePcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.064).toInt()
    return ShortArray(totalSamples) { i ->
        val t = i.toDouble() / sampleRate
        val attack = (t / 0.0025).coerceAtMost(1.0)
        val fundamental = 0.44 * sin(2 * PI * 440.0 * t) * exp(-55.0 * t)
        val harmonic2 = 0.18 * sin(2 * PI * 880.0 * t) * exp(-95.0 * t)
        val harmonic3 = 0.08 * sin(2 * PI * 1320.0 * t) * exp(-150.0 * t)
        (((fundamental + harmonic2 + harmonic3) * attack).coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

/** 音调模式切换 / 快捷刻度落点音：带纯五度泛音的清亮音阶铃音（约 96ms）。 */
internal fun synthesizePitchMilestonePcm(sampleRate: Int = 44100): ShortArray {
    val totalSamples = (sampleRate * 0.096).toInt()
    return ShortArray(totalSamples) { i ->
        val t = i.toDouble() / sampleRate
        val attack = (t / 0.002).coerceAtMost(1.0)
        val root = 0.42 * sin(2 * PI * 440.0 * t) * exp(-36.0 * t)
        val fifth = 0.22 * sin(2 * PI * 660.0 * t) * exp(-52.0 * t)
        val octave = 0.14 * sin(2 * PI * 880.0 * t) * exp(-78.0 * t)
        (((root + fifth + octave) * attack).coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
    }
}

internal object WheelTickPlayer {
    private var pool: SoundPool? = null
    @Volatile private var soundId = 0
    @Volatile private var selectSoundId = 0
    @Volatile private var windUpSoundId = 0
    @Volatile private var durationTickSoundId = 0
    @Volatile private var durationSnapSoundId = 0
    @Volatile private var volumePulseSoundId = 0
    @Volatile private var pitchToneSoundId = 0
    @Volatile private var pitchMilestoneSoundId = 0

    suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
        load(context.applicationContext)
    }

    private fun ensureWavFile(context: Context, name: String, samples: ShortArray): File {
        val file = File(context.cacheDir, name)
        if (file.length() != 44L + 2L * samples.size) {
            file.writeBytes(buildMonoPcm16Wav(samples))
        }
        return file
    }

    @Synchronized
    private fun load(context: Context) {
        if (pool != null) return
        try {
            val file = ensureWavFile(context, "wheel_clock_tick_v1.wav", synthesizeClockTickPcm())
            val selectFile = ensureWavFile(context, "library_select_tick_v1.wav", synthesizeSoftSelectPcm())
            val windUpFile = ensureWavFile(context, "windup_ratchet_v2.wav", synthesizeWindUpPcm())
            val durationTickFile = ensureWavFile(context, "rec_duration_tick_v1.wav", synthesizeDurationTickPcm())
            val durationSnapFile = ensureWavFile(context, "rec_duration_snap_v1.wav", synthesizeDurationSnapPcm())
            val volumePulseFile = ensureWavFile(context, "rec_volume_pulse_v1.wav", synthesizeVolumePulsePcm())
            val pitchToneFile = ensureWavFile(context, "rec_pitch_tone_v1.wav", synthesizePitchTonePcm())
            val pitchMilestoneFile = ensureWavFile(context, "rec_pitch_milestone_v1.wav", synthesizePitchMilestonePcm())

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val player = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attributes).build()
            pool = player
            var pendingTickId = 0
            var pendingSelectId = 0
            var pendingWindUpId = 0
            var pendingDurationTickId = 0
            var pendingDurationSnapId = 0
            var pendingVolumePulseId = 0
            var pendingPitchToneId = 0
            var pendingPitchMilestoneId = 0
            player.setOnLoadCompleteListener { loaded, id, status ->
                synchronized(this) {
                    if (pool === loaded && status == 0) {
                        when (id) {
                            pendingTickId -> soundId = id
                            pendingSelectId -> selectSoundId = id
                            pendingWindUpId -> windUpSoundId = id
                            pendingDurationTickId -> durationTickSoundId = id
                            pendingDurationSnapId -> durationSnapSoundId = id
                            pendingVolumePulseId -> volumePulseSoundId = id
                            pendingPitchToneId -> pitchToneSoundId = id
                            pendingPitchMilestoneId -> pitchMilestoneSoundId = id
                        }
                    }
                }
            }
            pendingTickId = player.load(file.absolutePath, 1)
            pendingSelectId = player.load(selectFile.absolutePath, 1)
            pendingWindUpId = player.load(windUpFile.absolutePath, 1)
            pendingDurationTickId = player.load(durationTickFile.absolutePath, 1)
            pendingDurationSnapId = player.load(durationSnapFile.absolutePath, 1)
            pendingVolumePulseId = player.load(volumePulseFile.absolutePath, 1)
            pendingPitchToneId = player.load(pitchToneFile.absolutePath, 1)
            pendingPitchMilestoneId = player.load(pitchMilestoneFile.absolutePath, 1)
            if (
                pendingTickId == 0 &&
                pendingSelectId == 0 &&
                pendingWindUpId == 0 &&
                pendingDurationTickId == 0 &&
                pendingDurationSnapId == 0 &&
                pendingVolumePulseId == 0 &&
                pendingPitchToneId == 0 &&
                pendingPitchMilestoneId == 0
            ) discard()
        } catch (_: Exception) {
            discard()
        }
    }

    private fun discard() {
        runCatching { pool?.release() }
        pool = null
        soundId = 0
        selectSoundId = 0
        windUpSoundId = 0
        durationTickSoundId = 0
        durationSnapSoundId = 0
        volumePulseSoundId = 0
        pitchToneSoundId = 0
        pitchMilestoneSoundId = 0
    }

    private fun playIfNormal(context: Context, id: Int, volume: Float, rate: Float = 1f) {
        if (id == 0) return
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                val gain = volume.coerceIn(0f, 1f)
                pool?.play(id, gain, gain, 0, 0, rate.coerceIn(0.5f, 2f))
            }
        }
    }

    fun play(context: Context) {
        playIfNormal(context, soundId, 0.6f)
    }

    fun playSelect(context: Context) {
        playIfNormal(context, selectSoundId.takeIf { it != 0 } ?: soundId, 0.48f)
    }

    fun playWindUp(context: Context) {
        playIfNormal(context, windUpSoundId.takeIf { it != 0 } ?: soundId, 0.72f)
    }

    fun playDurationTick(context: Context, seconds: Int, isSnap: Boolean) {
        val id = if (isSnap) {
            durationSnapSoundId.takeIf { it != 0 } ?: durationTickSoundId.takeIf { it != 0 } ?: soundId
        } else {
            durationTickSoundId.takeIf { it != 0 } ?: soundId
        }
        val gain = if (isSnap) 0.68f else 0.50f
        playIfNormal(context, id, gain, recognitionDurationRate(seconds))
    }

    fun playVolumePulse(context: Context, volume: Int) {
        val id = volumePulseSoundId.takeIf { it != 0 } ?: soundId
        playIfNormal(context, id, recognitionVolumeGain(volume), recognitionVolumeRate(volume))
    }

    fun playPitchTone(context: Context, pitch: Int, isMilestone: Boolean) {
        val id = if (isMilestone) {
            pitchMilestoneSoundId.takeIf { it != 0 } ?: pitchToneSoundId.takeIf { it != 0 } ?: selectSoundId
        } else {
            pitchToneSoundId.takeIf { it != 0 } ?: selectSoundId
        }
        val gain = if (isMilestone) 0.64f else 0.48f
        playIfNormal(context, id, gain, recognitionPitchRate(pitch))
    }

    fun playWeekdayToggle(context: Context, displaySlot: Int, selected: Boolean) {
        val id = pitchToneSoundId.takeIf { it != 0 } ?: selectSoundId.takeIf { it != 0 } ?: soundId
        val gain = if (selected) 0.50f else 0.30f
        playIfNormal(context, id, gain, weekdayScaleRate(displaySlot, selected))
    }
}
