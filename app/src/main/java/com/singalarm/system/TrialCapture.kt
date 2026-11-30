package com.singalarm.system

import android.content.Context
import android.os.Build
import com.singalarm.audio.MatchFrame
import com.singalarm.audio.MelodyTemplate
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

/** Explicit preview-only recording. Publish the manifest after finalizing both WAV headers. */
internal class TrialCapture(c: Context, sampleRate: Int, template: MelodyTemplate, song: String, gate: Double) : AutoCloseable {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val capacity = java.util.concurrent.Semaphore(128)
    @Volatile private var failed = false
    private var files: TrialFiles? = null

    init {
        val context = c.applicationContext
        worker.execute {
            try { files = TrialFiles(context, sampleRate, template, song, gate) }
            catch (e: Exception) { fail(e) }
        }
    }

    private fun fail(e: Exception) {
        failed = true
        android.util.Log.w("TrialCapture", "Trial recording incomplete", e)
    }

    fun append(block: ShortArray, position: Long, sample: Long, monoNanos: Long, frame: MatchFrame) {
        if (failed) return
        if (!capacity.tryAcquire()) {
            fail(IllegalStateException("Trial writer fell behind"))
            return
        }
        worker.execute {
            try { if (!failed) files?.append(block, position, sample, monoNanos, frame) }
            catch (e: Exception) { fail(e) }
            finally { capacity.release() }
        }
    }

    override fun close() {
        worker.execute {
            try { files?.finish(!failed) }
            catch (e: Exception) { fail(e) }
        }
        worker.shutdown()
    }
}

private class TrialFiles(c:Context, val sampleRate:Int, val template:MelodyTemplate,
                           val song:String, val gate:Double) {
    private val id=UUID.randomUUID().toString()
    private val dir=File(c.getExternalFilesDir(null),"trials/$id").apply { check(mkdirs()) }
    private val recording=Wave(File(dir,"recording.wav"),sampleRate)
    private val reference=Wave(File(dir,"reference.wav"),MelodyTemplate.RATE)
    private val trace=File(dir,"trace.jsonl").bufferedWriter()
    fun append(block:ShortArray, position:Long, sample:Long, monoNanos:Long, frame:MatchFrame) {
        recording.append(block)
        val count=block.size*MelodyTemplate.RATE/sampleRate
        val start=position*MelodyTemplate.RATE/1000
        reference.append(ShortArray(count) { i ->
            if(position<0) 0 else template.reference.getOrNull((start+i).toInt())?:0
        })
        trace.write(JSONObject().put("firstSample",sample).put("blockReadMonotonicNs",monoNanos)
            .put("clipMs",if(position<0) JSONObject.NULL else position)
            .put("totalMs",frame.totalMs).put("status",frame.status).put("dbfs",frame.dbfs?:JSONObject.NULL)
            .put("userHz",frame.userHz?:JSONObject.NULL).toString())
        trace.newLine()
    }
    fun finish(publish: Boolean) {
        try { trace.close() } finally { try { recording.close() } finally { reference.close() } }
        if (!publish) return
        fun describe(w:Wave):JSONObject {
            val digest=MessageDigest.getInstance("SHA-256")
            w.file.inputStream().buffered().use { stream ->
                val buf=ByteArray(8192)
                while(true) { val n=stream.read(buf); if(n<=0) break; digest.update(buf,0,n) }
            }
            return JSONObject().put("file",w.file.name).put("sampleRate",w.rate)
                .put("sha256",digest.digest().joinToString("") { "%02x".format(it) })
        }
        File(dir,"input.json").writeText(JSONObject().put("trialId",id).put("version",1)
            .put("recording",describe(recording)).put("reference",describe(reference))
            .put("referenceSource","decoded mono reference indexed by MediaPlayer position")
            .put("trace","trace.jsonl").put("minDbfs",gate).put("ringUri",song)
            .put("model",Build.MODEL).put("sdk",Build.VERSION.SDK_INT).toString(2))
    }
    private class Wave(val file:File,val rate:Int):AutoCloseable {
        private val output=RandomAccessFile(file,"rw").apply { write(ByteArray(44)) }
        fun append(block:ShortArray) {
            val bytes=ByteBuffer.allocate(block.size*2).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asShortBuffer().put(block); output.write(bytes.array())
        }
        override fun close() {
            val size=(output.length()-44).toInt()
            val h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36+size).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
            output.seek(0); output.write(h.array()); output.close()
        }
    }
}
