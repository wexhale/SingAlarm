package com.singalarm.audio

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.*

class MelodyTemplate(val reference: ShortArray, val pitches: FloatArray) {
    init {
        require(reference.size in FRAME..MAX_SAMPLES && pitches.size == reference.size / FRAME)
        require(pitches.all { it == 0f || it in 65f..1000f } && pitches.any { it > 0 }) {
            com.singalarm.data.TrackErrorCode.NO_STABLE_MELODY
        }
    }

    fun save(file: File) {
        val parent = file.absoluteFile.parentFile!!
        parent.mkdirs()
        val temporary = File.createTempFile("melody-", ".tmp", parent)
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(reference.size)
                for (sample in reference) out.writeShort(sample.toInt())
                for (pitch in pitches) out.writeFloat(pitch)
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    companion object {
        const val RATE = 8000
        const val FRAME = 320
        const val MAX_SAMPLES = RATE * 60 * 15
        private const val MAGIC = 0x53415431

        fun load(file: File): MelodyTemplate = DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readInt() == MAGIC) { "模板版本不兼容" }
            val size = input.readInt()
            require(size in FRAME..MAX_SAMPLES && file.length() == 8L + 2L * size + 4L * (size / FRAME)) { "模板损坏" }
            MelodyTemplate(ShortArray(size) { input.readShort() }, FloatArray(size / FRAME) { input.readFloat() })
        }

        fun load(stream: java.io.InputStream): MelodyTemplate = DataInputStream(stream.buffered()).use { input ->
            require(input.readInt() == MAGIC) { "模板版本不兼容" }
            val size = input.readInt()
            require(size in FRAME..MAX_SAMPLES) { "模板损坏" }
            MelodyTemplate(ShortArray(size) { input.readShort() }, FloatArray(size / FRAME) { input.readFloat() })
        }
    }
}

// The first strong autocorrelation peak favors the fundamental over octave multiples.
internal fun pitch(samples: DoubleArray): Double? {
    val mean = samples.average()
    val centered = DoubleArray(samples.size) { samples[it] - mean }
    val energy = centered.sumOf { it * it }
    if (energy < samples.size * 1e-7) return null
    val scores = DoubleArray(min(122, samples.size / 2))
    for (lag in 7 until scores.size) {
        var sum = 0.0
        for (i in lag until samples.size) sum += centered[i] * centered[i-lag]
        scores[lag] = sum / energy
    }
    val best = scores.maxOrNull() ?: return null
    for (lag in 8 until scores.lastIndex) {
        if (scores[lag] >= max(.50, best * .93) && scores[lag] >= scores[lag+1] && scores[lag] > scores[lag-1])
            return MelodyTemplate.RATE.toDouble() / lag
    }
    return null
}
