package com.singalarm.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.singalarm.data.Prefs
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlin.math.roundToInt

data class ClipExportResult(val file: File, val uri: String, val actualDurationMs: Long)

internal data class ClipEncoding(val rate: Int, val channels: Int, val bitRate: Int = 128_000)

internal fun clipEncoding(rate: Int, channels: Int): ClipEncoding {
    require(rate > 0 && channels > 0)
    return ClipEncoding(rate, channels.coerceAtMost(2))
}

internal fun clippedPcm(
    buffer: ByteBuffer, channels: Int, floating: Boolean, rate: Int,
    timestampUs: Long, startUs: Long, endUs: Long
): ShortArray {
    val frameBytes = channels * if (floating) 4 else 2
    val frames = buffer.remaining() / frameBytes
    fun boundary(time: Long): Int {
        val delta = (time - timestampUs).coerceIn(0L, frames * 1_000_000L / rate + 1)
        return ((delta * rate + 999_999) / 1_000_000).coerceAtMost(frames.toLong()).toInt()
    }
    val first = boundary(startUs)
    val last = boundary(endUs)
    val outChannels = channels.coerceAtMost(2)
    val output = ShortArray((last - first) * outChannels)
    buffer.order(ByteOrder.nativeOrder())
    buffer.position(buffer.position() + first * frameBytes)
    if (!floating && channels <= 2) {
        buffer.asShortBuffer().get(output)
        return output
    }
    for (frame in 0 until last - first) {
        var left = 0
        var right = 0
        for (channel in 0 until channels) {
            val sample = if (floating) {
                val value = buffer.float
                if (value.isNaN()) 0 else (value.coerceIn(-1f, 1f) * 32768)
                    .roundToInt().coerceIn(-32768, 32767)
            } else buffer.short.toInt()
            if (channel % 2 == 0) left += sample else right += sample
        }
        output[frame * outChannels] = (left / ((channels + 1) / 2)).toShort()
        if (outChannels == 2) output[frame * 2 + 1] = (right / (channels / 2)).toShort()
    }
    return output
}

private val activeClipWrites = mutableSetOf<File>()

internal fun cleanInterruptedClips(directory: File) = synchronized(activeClipWrites) {
    directory.listFiles()?.filter { it.isFile && it.extension == "tmp" && it !in activeClipWrites }
        ?.forEach { check(it.delete() || !it.exists()) }
    Unit
}

internal fun publishClip(file: File, write: (File) -> Long): Long {
    val directory = requireNotNull(file.parentFile)
    check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
    val temp = File(file.parentFile, file.name + ".tmp")
    synchronized(activeClipWrites) { check(activeClipWrites.add(temp)) }
    try {
        val duration = write(temp)
        check(temp.length() > 0 && temp.renameTo(file)) { "Cannot publish audio clip" }
        return duration
    } finally {
        synchronized(activeClipWrites) {
            activeClipWrites.remove(temp)
            check(temp.delete() || !temp.exists())
        }
    }
}

object AudioClipper {
    fun export(
        context: Context, sourceUri: String, startMs: Long, endMs: Long,
        isCancelled: () -> Boolean = { false }
    ): ClipExportResult {
        require(startMs >= 0 && endMs > startMs)
        val startUs = Math.multiplyExact(startMs, 1000L)
        val endUs = Math.multiplyExact(endMs, 1000L)
        val checkCancelled = { if (isCancelled()) throw CancellationException("Clip export cancelled") }
        checkCancelled()
        val file = Prefs.clipFile(context, UUID.randomUUID().toString())
        val duration = publishClip(file) { temp ->
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            val writer = AacWriter(temp, checkCancelled)
            try {
                extractor.setDataSource(context, Uri.parse(sourceUri), null)
                val track = (0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                extractor.selectTrack(track)
                extractor.seekTo((startUs - 500_000).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val format = extractor.getTrackFormat(track)
                val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                decoder = codec
                codec.configure(format, null, null, 0)
                codec.start()
                var inputEnded = false
                val info = MediaCodec.BufferInfo()
                while (true) {
                    checkCancelled()
                    if (!inputEnded) {
                        val input = codec.dequeueInputBuffer(0)
                        if (input >= 0) {
                            val time = extractor.sampleTime
                            val size = if (time < 0) -1 else extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                            inputEnded = size < 0
                            if (inputEnded) codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            else {
                                codec.queueInputBuffer(input, 0, size, time, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, 1000)
                    if (index < 0) continue
                    try {
                        if (info.size > 0 && info.presentationTimeUs < endUs) {
                            val decoded = codec.getOutputFormat(index)
                            val channels = decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            val rate = decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val encoding = decoded.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                            require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT)
                            val buffer = codec.getOutputBuffer(index)!!
                            buffer.limit(info.offset + info.size)
                            buffer.position(info.offset)
                            val pcm = clippedPcm(buffer, channels, encoding == AudioFormat.ENCODING_PCM_FLOAT,
                                rate, info.presentationTimeUs, startUs, endUs)
                            if (pcm.isNotEmpty()) writer.write(pcm, clipEncoding(rate, channels))
                        }
                    } finally {
                        codec.releaseOutputBuffer(index, false)
                    }
                    if (info.presentationTimeUs >= endUs || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                writer.finish()
            } finally {
                try { writer.close() } finally {
                    try { decoder?.release() } finally { extractor.release() }
                }
            }.also { checkCancelled() }
        }
        return ClipExportResult(file, Uri.fromFile(file).toString(), duration)
    }
}

private class AacWriter(private val file: File, private val checkCancelled: () -> Unit) {
    private lateinit var config: ClipEncoding
    private lateinit var codec: MediaCodec
    private lateinit var muxer: MediaMuxer
    private var track = -1
    private var frames = 0L
    private val info = MediaCodec.BufferInfo()

    private fun start(spec: ClipEncoding) {
        config = spec
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, spec.rate, spec.channels)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, spec.bitRate)
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    fun write(samples: ShortArray, spec: ClipEncoding) {
        if (!::codec.isInitialized) start(spec)
        check(config == spec) { "Audio format changed during clip" }
        var offset = 0
        while (offset < samples.size) {
            val index = nextInput()
            val input = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            val count = minOf(input.remaining() / spec.channels * spec.channels, samples.size - offset)
            check(count > 0)
            input.put(samples, offset, count)
            codec.queueInputBuffer(index, 0, count * 2, frames * 1_000_000L / spec.rate, 0)
            offset += count
            frames += count / spec.channels
        }
    }

    private fun nextInput(): Int {
        while (true) {
            checkCancelled()
            drain(false)
            val index = codec.dequeueInputBuffer(1000)
            if (index >= 0) return index
        }
    }

    fun finish(): Long {
        check(frames > 0) { "Selected range contains no audio" }
        codec.queueInputBuffer(nextInput(), 0, 0, frames * 1_000_000L / config.rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
        muxer.stop()
        return (frames * 1000 + config.rate / 2) / config.rate
    }

    private fun drain(untilEnd: Boolean) {
        while (true) {
            checkCancelled()
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) 1000 else 0)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                }
                index >= 0 -> {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
                            muxer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                    } finally {
                        codec.releaseOutputBuffer(index, false)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER && !untilEnd -> return
            }
        }
    }

    fun close() {
        try { if (::codec.isInitialized) codec.release() } finally {
            if (::muxer.isInitialized) muxer.release()
        }
    }
}
