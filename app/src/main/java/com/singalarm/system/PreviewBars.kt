package com.singalarm.system

import android.graphics.*
import kotlin.math.*

internal fun lockGradient(singing: Boolean) = if (singing)
    intArrayOf(0xff353849.toInt(),0xff20232a.toInt(),0xff15161c.toInt())
else intArrayOf(0xff30423d.toInt(),0xff192222.toInt(),0xff111718.toInt())

internal class SweepBars(private val mixed: Boolean, private val voice: Boolean) {
    companion object {
        const val COLUMNS = 125
        const val COLUMN_NS = 40_000_000L
    }

    private val stamps = LongArray(COLUMNS) { -1 }
    private val energy = DoubleArray(COLUMNS)
    private val counts = IntArray(COLUMNS)
    private val paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }

    fun append(slot: Long, pcm: ShortArray?, offset: Int, length: Int) {
        if (slot < 0) return
        val i = (slot % COLUMNS).toInt()
        if (stamps[i] > slot) return
        if (stamps[i] != slot) {
            stamps[i] = slot
            energy[i] = 0.0
            counts[i] = 0
        }
        if (pcm == null || offset !in pcm.indices) return
        val count = min(length, pcm.size - offset)
        for (j in offset until offset + count) energy[i] += pcm[j].toDouble() * pcm[j]
        counts[i] += count
    }

    fun microphone(pcm: ShortArray, startNs: Long, rate: Int) {
        var offset = 0
        while (offset < pcm.size) {
            val time = startNs + offset * 1_000_000_000L / rate
            val slot = Math.floorDiv(time, COLUMN_NS)
            val remainingNs = (slot + 1) * COLUMN_NS - time
            val count = min(pcm.size - offset, ((remainingNs * rate + 999_999_999) / 1_000_000_000).toInt())
            append(slot, pcm, offset, count)
            offset += count
        }
    }

    fun position(column: Int, elapsedNs: Long): Float {
        val stamp = stamps[column]
        if (stamp < 0) return -1f
        return (elapsedNs - stamp * COLUMN_NS).toFloat() / (COLUMNS * COLUMN_NS)
    }

    fun halfHeight(column: Int, height: Float, stroke: Float): Float {
        val rms = sqrt(energy[column] / max(1, counts[column])) / 32768
        return (height * .4f - stroke / 2).coerceAtLeast(0f) * sqrt(rms.coerceIn(0.0,1.0)).toFloat()
    }

    fun draw(canvas: Canvas, width: Float, height: Float, elapsedNs: Long) {
        val step = width / COLUMNS
        paint.strokeWidth = min(step * .52f, height * .8f)
        for (i in stamps.indices) {
            val fraction = position(i, elapsedNs)
            if (fraction < 0f || fraction >= 1f) continue
            paint.color = when {
                voice -> 0xffb4a4ee.toInt()
                !mixed -> 0xff79dfc9.toInt()
                else -> androidx.core.graphics.ColorUtils.blendARGB(0xff79dfc9.toInt(), 0xffb4a4ee.toInt(),
                    (1f - cos(i * PI / 16).toFloat()) / 2)
            }
            val x = fraction * width
            val half = halfHeight(i, height, paint.strokeWidth)
            if (half == 0f) canvas.drawPoint(x, height / 2, paint)
            else canvas.drawLine(x, height / 2 - half, x, height / 2 + half, paint)
        }
    }
}

internal class PreviewBars(val mixed: Boolean, val voice: Boolean = false) {
    private val levels = FloatArray(144)
    private var newest = 0
    private var energy = 0.0
    private var samples = 0
    private val paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    internal fun levelAt(column: Int) = levels[(newest + column) % levels.size]

    private fun push(level: Float) {
        newest = (newest + levels.lastIndex) % levels.size
        levels[newest] = level
    }

    fun recording(block: ShortArray) {
        for (sample in block) {
            energy += sample.toDouble() * sample
            if (++samples == 640) {
                push((sqrt(energy / samples) / 32768 * 4).toFloat())
                samples = 0
                energy = 0.0
            }
        }
    }

    fun reference(pcm: ShortArray?, start: Int, count: Int = 320) {
        var sum = 0.0
        if (pcm == null || start !in pcm.indices) {
            push(0f)
            return
        }
        val available = min(count, pcm.size - start)
        for (i in start until start + available) sum += pcm[i].toDouble() * pcm[i]
        push((sqrt(sum / available) / 32768 * 4).toFloat())
    }

    fun overview() {
        for (i in levels.indices)
            levels[i] = (abs(sin(i * .076) * cos(i * .19)) * (.55 + .45 * abs(sin(i * 1.37)))).toFloat()
    }

    fun draw(canvas: Canvas, width: Float, height: Float,
             progress: Float, musicColor: Int = 0xff79dfc9.toInt(), voiceColor: Int = 0xffb4a4ee.toInt()) {
        val step = width / levels.size
        for (i in levels.indices) {
            val blend = if (mixed) (1f - abs((i + .5f) / levels.size / .3f % 2f - 1f)) else if (voice) 1f else 0f
            paint.color = androidx.core.graphics.ColorUtils.blendARGB(musicColor, voiceColor, blend)
            val x = ((i + .5f) / levels.size + progress) % 1f * width
            val half = max(step * .12f, height * .40f * levelAt(i).coerceIn(0f,1f))
            paint.strokeWidth = step * .60f
            paint.alpha = 48
            canvas.drawLine(x,height/2-half,x,height/2+half,paint)
            paint.strokeWidth = step * .32f
            paint.alpha = 255
            canvas.drawLine(x,height/2-half,x,height/2+half,paint)
        }
    }
}
