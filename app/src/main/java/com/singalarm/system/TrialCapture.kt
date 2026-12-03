package com.singalarm.system

import android.content.Context
import org.json.JSONArray
import com.singalarm.audio.SingingSlice
import com.singalarm.audio.StreamingSingingMatcher
import com.singalarm.audio.MelodyTemplate
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

/** Explicit preview-only recording. Publish the manifest after finalizing both WAV headers. */
internal class TrialCapture(c: Context, sampleRate: Int, template: MelodyTemplate, settings: SingingSettings, durationMs: Long) : AutoCloseable {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val capacity = java.util.concurrent.Semaphore(128)
    @Volatile private var failed = false
    private var files: TrialFiles? = null

    init {
        val context = c.applicationContext
        worker.execute {
            try { files = TrialFiles(context, sampleRate, template, settings, durationMs) }
            catch (e: Exception) { fail(e) }
        }
    }

    private fun fail(e: Exception) {
        failed = true
        android.util.Log.w("TrialCapture", "Trial recording incomplete", e)
    }

    fun append(block: ShortArray, anchor: CaptureAnchor, rows: List<SingingSlice>) {
        if (failed) return
        if (!capacity.tryAcquire()) {
            fail(IllegalStateException("Trial writer fell behind"))
            return
        }
        worker.execute {
            try { if (!failed) files?.append(block, anchor, rows) }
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
                           val settings: SingingSettings, val durationMs: Long) {
    private val id=UUID.randomUUID().toString()
    private val dir=File(c.getExternalFilesDir(null),"trials/$id").apply { check(mkdirs()) }
    private val recording=Wave(File(dir,"recording.wav"),sampleRate)
    private val reference=Wave(File(dir,"reference.wav"),MelodyTemplate.RATE)
    private val trace=File(dir,"trace.jsonl").bufferedWriter()
    private val anchors = JSONArray()
    private var fileSample = 0L
    init { reference.append(template.reference) }

    fun append(block: ShortArray, anchor: CaptureAnchor, rows: List<SingingSlice>) {
        if (anchor.firstSample == 0L) {
            if (anchor.endsPrevious && anchors.length() > 0)
                anchors.getJSONObject(anchors.length() - 1).put("naturalEnd", true)
            anchors.put(JSONObject().put("fileSample", fileSample).put("firstSample", 0)
                .put("generation", anchor.generation).put("clipMs", anchor.clipMs).put("naturalEnd", false))
        }
        recording.append(block)
        fileSample += block.size
        for (row in rows) {
            val phrases = JSONArray()
            for (p in row.phrases) phrases.put(JSONObject().put("startMs", p.startMs)
                .put("endMs", p.endMs).put("passed", p.passed))
            val intervals = JSONArray()
            for (i in row.intervals) intervals.put(JSONObject().put("firstSample", i.firstSample)
                .put("endSample", i.endSample))
            trace.write(JSONObject().put("generation", row.generation).put("firstSample", row.firstSample)
                .put("endSample", row.endSample).put("clipMs", row.clipMs).put("offsetMs", row.offsetMs ?: JSONObject.NULL)
                .put("playbackDbfs", row.playbackDbfs ?: JSONObject.NULL).put("residualDbfs", row.residualDbfs ?: JSONObject.NULL)
                .put("hz", row.hz ?: JSONObject.NULL).put("phrases", phrases).put("intervals", intervals)
                .put("totalSamples", row.totalSamples).put("valid", row.valid).put("unlocked", row.unlocked).toString())
            trace.newLine()
        }
    }
    fun finish(publish: Boolean) {
        try { trace.close() } finally { try { recording.close() } finally { reference.close() } }
        if (!publish || fileSample == 0L) return
        fun describe(w:Wave):JSONObject {
            val digest=MessageDigest.getInstance("SHA-256")
            w.file.inputStream().buffered().use { stream ->
                val buf=ByteArray(8192)
                while(true) { val n=stream.read(buf); if(n<=0) break; digest.update(buf,0,n) }
            }
            return JSONObject().put("file",w.file.name)
                .put("sha256",digest.digest().joinToString("") { "%02x".format(it) })
        }
        val frames = JSONArray()
        template.pitches.forEachIndexed { i, hz ->
            frames.put(JSONObject().put("timeMs", i * 40).put("hz", if (hz > 0) hz.toDouble() else JSONObject.NULL))
        }
        val manifest = JSONObject().put("trialId", id).put("version", 2)
            .put("parameterVersion", StreamingSingingMatcher.PARAMETER_VERSION)
            .put("recording", describe(recording)).put("reference", describe(reference))
            .put("template", JSONObject().put("frameMs", 40).put("frames", frames))
            .put("anchors", anchors).put("settings", JSONObject().put(SingingSettings.VOLUME, settings.volume)
                .put(SingingSettings.PITCH, settings.pitch).put("durationMs", durationMs))
        val pending = File(dir, "input.tmp")
        pending.writeText(manifest.toString())
        check(pending.renameTo(File(dir, "input.json")))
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
