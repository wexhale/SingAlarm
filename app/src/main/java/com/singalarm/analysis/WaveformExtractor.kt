package com.singalarm.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.singalarm.data.TrackErrorCode
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object WaveformExtractor {
    suspend fun extract(context: Context, uri: Uri, bars: Int = 72): FloatArray = withContext(Dispatchers.IO) {
        require(bars > 0)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error(TrackErrorCode.NO_AUDIO_TRACK)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = format.getLong(MediaFormat.KEY_DURATION, 0L)
            require(durationUs > 0) { TrackErrorCode.DURATION_UNREADABLE }
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                decoder.configure(format, null, null, 0)
                decoder.start()
                val rms = FloatArray(bars)
                for (i in rms.indices) {
                    ensureActive()
                    extractor.seekTo(i * durationUs / bars, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    if (i > 0) decoder.flush()
                    rms[i] = readWindow(extractor, decoder)
                }
                normalize(rms)
            } finally {
                decoder.release()
            }
        } finally {
            extractor.release()
        }
    }

    private suspend fun readWindow(extractor: MediaExtractor, decoder: MediaCodec): Float {
        val context = currentCoroutineContext()
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var buffers = 0
        var samples = 0
        var sumSquares = 0.0
        while (buffers < 2) {
            context.ensureActive()
            var fedInput = false
            if (!inputEnded) {
                val index = decoder.dequeueInputBuffer(0)
                if (index >= 0) {
                    val input = checkNotNull(decoder.getInputBuffer(index))
                    val size = extractor.readSampleData(input, 0)
                    inputEnded = size < 0
                    if (inputEnded) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                    fedInput = true
                }
            }
            val index = decoder.dequeueOutputBuffer(info, if (fedInput) 0L else 5_000L)
            if (index < 0) continue
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val encoding = decoder.getOutputFormat(index)
                        .getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    val width = when (encoding) {
                        AudioFormat.ENCODING_PCM_FLOAT -> 4
                        AudioFormat.ENCODING_PCM_16BIT -> 2
                        else -> error(TrackErrorCode.UNSUPPORTED_PCM)
                    }
                    val pcm = checkNotNull(decoder.getOutputBuffer(index)).order(ByteOrder.nativeOrder())
                    pcm.limit(info.offset + info.size)
                    pcm.position(info.offset)
                    while (pcm.remaining() >= width) {
                        val sample = if (width == 4) pcm.float.toDouble() else pcm.short / 32768.0
                        if (sample.isFinite()) {
                            sumSquares += sample * sample
                            samples++
                        }
                    }
                    buffers++
                }
            } finally {
                decoder.releaseOutputBuffer(index, false)
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        return if (samples == 0) 0f else sqrt(sumSquares / samples).toFloat()
    }

    internal fun normalize(rms: FloatArray): FloatArray {
        val sorted = rms.sortedArray()
        val percentile = sorted[ceil(sorted.size * 0.95).toInt() - 1]
        val peak = if (percentile > 0f) percentile else sorted.last().coerceAtLeast(Float.MIN_VALUE)
        return FloatArray(rms.size) { sqrt((rms[it] / peak).coerceIn(0f, 1f)).coerceAtLeast(0.08f) }
    }
}
