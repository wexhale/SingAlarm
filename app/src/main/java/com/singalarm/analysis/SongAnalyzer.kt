package com.singalarm.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.singalarm.audio.MelodyTemplate
import com.singalarm.audio.pitch
import com.singalarm.audio.MelodicCollector
import com.singalarm.data.TrackErrorCode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import kotlin.math.*

object SongAnalyzer {
    fun analyze(context: Context, uri: Uri, isCancelled: () -> Boolean, onProgress: (Int) -> Unit): MelodyTemplate {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error(TrackErrorCode.NO_AUDIO_TRACK)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder = codec
            codec.configure(format, null, null, 0)
            codec.start()
            var output = format
            var ended = false
            val info = MediaCodec.BufferInfo()
            val collector = Collector()
            var progress = -1
            while (true) {
                if (isCancelled()) {
                    throw CancellationException("分析任务已替换")
                }
                if (!ended) {
                    val i = codec.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val input = codec.getInputBuffer(i)!!
                        val count = extractor.readSampleData(input, 0)
                        if (count < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            ended = true
                        } else {
                            codec.queueInputBuffer(i, 0, count, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val i = codec.dequeueOutputBuffer(info, 10000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) output = codec.outputFormat
                if (i < 0) continue
                if (info.size > 0) {
                    val pcm = codec.getOutputBuffer(i)!!.order(ByteOrder.nativeOrder())
                    pcm.position(info.offset)
                    pcm.limit(info.offset + info.size)
                    collector.append(pcm, output.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        output.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                        output.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))
                    val next = if (duration > 0) (info.presentationTimeUs * 99 / duration).coerceIn(0,99).toInt() else 0
                    if (next != progress) { onProgress(next); progress = next }
                }
                codec.releaseOutputBuffer(i, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
            return collector.finish()
        } finally {
            try { decoder?.release() } finally {
                extractor.release()
            }
        }
    }

    internal class Collector : MelodicCollector {
        override fun appendPcm16Mono(samples: ShortArray, count: Int, sampleRateHz: Int) {
            require(count in 0..samples.size && sampleRateHz >= 8000)
            for (i in 0 until count) accumulate(samples[i] / 32768.0, 0.0, sampleRateHz)
        }
        private var samples = ShortArray(65536)
        private var count = 0
        private val f0 = mutableListOf<Float>()
        private val frame = DoubleArray(MelodyTemplate.FRAME)
        private var phase = 0
        private var midSum = 0.0
        private var sideSum = 0.0
        private var inputFrames = 0
        private var low = 0.0
        private var high = 0.0
        private var midPower = 0.0
        private var sidePower = 0.0

        fun append(pcm: ByteBuffer, rate: Int, channels: Int, encoding: Int) {
            require(rate >= 8000 && channels >= 1) { TrackErrorCode.UNSUPPORTED_SAMPLE_FORMAT }
            val width = when (encoding) {
                AudioFormat.ENCODING_PCM_16BIT -> 2
                AudioFormat.ENCODING_PCM_FLOAT -> 4
                else -> error(TrackErrorCode.UNSUPPORTED_PCM)
            }
            while (pcm.remaining() >= channels * width) {
                fun sample() = if (width == 2) pcm.short / 32768.0 else pcm.float.toDouble()
                val left = sample()
                val right = if (channels > 1) sample() else left
                if (channels > 2) pcm.position(pcm.position() + (channels - 2) * width)
                accumulate((left + right) * .5, (left - right) * .5, rate)
            }
        }

        private fun accumulate(mid: Double, side: Double, rate: Int) {
            midSum += mid
            sideSum += side
            inputFrames++
            phase += 8000
            if (phase >= rate) {
                phase -= rate
                appendSample(midSum / inputFrames, sideSum / inputFrames)
                inputFrames = 0
                midSum = 0.0
                sideSum = 0.0
            }
        }

        private fun appendSample(mid: Double, side: Double) {
            require(count < MelodyTemplate.MAX_SAMPLES) { TrackErrorCode.SONG_TOO_LONG }
            if (count == samples.size) samples = samples.copyOf(min(samples.size * 2, MelodyTemplate.MAX_SAMPLES))
            samples[count] = (mid * 32768).roundToInt().coerceIn(-32768,32767).toShort()
            // Attenuate stereo ambience and frequencies outside the vocal register.
            midPower = .985 * midPower + .015 * mid * mid
            sidePower = .985 * sidePower + .015 * side * side
            low += .054 * (mid-low)
            high += .70 * (mid-high)
            frame[count % frame.size] = (high-low) * (midPower / (midPower + sidePower + 1e-12))
            count++
            if (count % frame.size == 0) f0.add(pitch(frame)?.toFloat() ?: 0f)
        }

        override fun finish(): MelodyTemplate {
            require(count >= 4000) { TrackErrorCode.SONG_TOO_SHORT }
            return MelodyTemplate(samples.copyOf(count), f0.toFloatArray())
        }
    }
}
