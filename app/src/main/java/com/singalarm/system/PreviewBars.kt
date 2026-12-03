package com.singalarm.system

import android.graphics.*
import kotlin.math.*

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

    fun overview(pcm: ShortArray?) {
        for (i in levels.indices.reversed()) reference(pcm, ((pcm?.size ?: 0).toLong() * i / levels.size).toInt())
    }

    fun draw(canvas: Canvas, width: Float, height: Float,
             musicColor: Int = 0xff79dfc9.toInt(), voiceColor: Int = 0xffb4a4ee.toInt()) {
        val step = width / levels.size
        for (i in levels.indices) {
            val blend = if (mixed) (1f - cos(i * PI / 36).toFloat()) / 2 else if (voice) 1f else 0f
            paint.color = androidx.core.graphics.ColorUtils.blendARGB(musicColor, voiceColor, blend)
            val x = (i + .5f) * step
            val half = max(step * .12f, height * .46f * levelAt(i).coerceIn(0f,1f))
            paint.strokeWidth = step * .60f
            paint.alpha = 48
            canvas.drawLine(x,height/2-half,x,height/2+half,paint)
            paint.strokeWidth = step * .32f
            paint.alpha = 255
            canvas.drawLine(x,height/2-half,x,height/2+half,paint)
        }
    }
}
