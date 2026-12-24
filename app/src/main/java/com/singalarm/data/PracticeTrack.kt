package com.singalarm.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.*

object PracticeTrack {
    const val FILE_NAME = "singalarm-practice.wav"

    fun isPracticeUri(uri: String): Boolean = uri.endsWith("/$FILE_NAME")

    fun create(context: Context): Track {
        val destination = File(context.filesDir, FILE_NAME)
        if (!destination.exists()) {
            val notes = intArrayOf(57,60,62,64,62,60,57,55,57,62,65,64,62,59,55,57)
            val rate = 16000
            val beat = rate * 3 / 4
            val dataSize = notes.size * beat * 2
            val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray()).putInt(dataSize + 36).put("WAVEfmt ".toByteArray())
            wav.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
            for (note in notes) {
                val frequency = 440 * 2.0.pow((note - 69) / 12.0)
                for (sample in 0 until beat) {
                    val phase = 2 * Math.PI * sample * frequency / rate
                    val envelope = minOf(1.0, sample / 400.0, (beat - sample) / 1100.0)
                    val tone = sin(phase) + 0.24 * sin(2 * phase) + 0.09 * sin(3 * phase)
                    wav.putShort((8000 * envelope * tone).toInt().toShort())
                }
            }
            val temp = File.createTempFile("practice-", ".wav", context.filesDir)
            try {
                temp.writeBytes(wav.array())
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }
        return Track(Uri.fromFile(destination).toString(), "跟唱练习曲", TrackStatus.QUEUED, durationMs = 12000)
    }
}
