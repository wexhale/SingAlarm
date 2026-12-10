package com.singalarm.ui.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandWaveTest {
    // Approved vertices are the reference for both amplitude and peak position.
    private val vertices = listOf(
        8 to 40, 26 to 40, 29 to 39, 31 to 42, 34 to 32, 37 to 43, 40 to 23, 41 to 55,
        44 to 39, 46 to 36, 49 to 44, 52 to 38, 55 to 42, 58 to 30, 61 to 41, 64 to 38,
        67 to 49, 70 to 39, 74 to 40, 78 to 29, 80 to 53, 84 to 37, 88 to 41, 91 to 33,
        94 to 40, 107 to 40, 111 to 38, 114 to 43, 117 to 32, 119 to 47, 122 to 38, 126 to 41,
        129 to 34, 132 to 44, 136 to 30, 138 to 52, 142 to 21, 144 to 48, 148 to 10, 150 to 67,
        154 to 24, 157 to 51, 161 to 15, 164 to 55, 168 to 31, 172 to 46, 176 to 35, 180 to 41,
        184 to 38, 188 to 42, 192 to 35, 196 to 40, 201 to 39, 205 to 42, 209 to 37, 214 to 40,
        221 to 40, 225 to 38, 228 to 43, 232 to 26, 234 to 53, 239 to 32, 241 to 48, 246 to 28,
        249 to 46, 254 to 20, 256 to 56, 261 to 9, 263 to 70, 268 to 22, 270 to 53, 274 to 12,
        277 to 61, 281 to 34, 285 to 48, 289 to 38, 293 to 42, 297 to 30, 300 to 46, 304 to 36,
        307 to 40, 312 to 40,
    )

    @Test fun linearWavePassesThroughAllVertices() {
        for ((x, y) in vertices) assertEquals("x=$x", y.toFloat(), sampleLinearWaveY(x.toFloat()), 0f)
    }

    @Test fun linearWaveFollowsEachChordAndKeepsFlatIntervalsAtForty() {
        for ((start, end) in vertices.zipWithNext()) {
            for (step in 1..15) {
                val fraction = step / 16f
                val x = start.first + fraction * (end.first - start.first)
                val expected = start.second + fraction * (end.second - start.second)
                val y = sampleLinearWaveY(x)
                assertEquals("x=$x", expected, y, 0f)
                if (start.second == end.second) assertEquals(40f, y, 0f)
            }
        }
    }

    @Test fun passesThroughAllOriginalVertices() {
        for ((x, y) in vertices) assertEquals("x=$x", y.toFloat(), sampleWaveY(x.toFloat()), 0f)
    }

    @Test fun preservesDirectionBetweenVerticesAndKeepsFlatIntervalsExactlyAtForty() {
        for ((start, end) in vertices.zipWithNext()) {
            val direction = end.second.compareTo(start.second)
            var previous = sampleWaveY(start.first.toFloat())
            for (step in 1..((end.first - start.first) * 16)) {
                val x = start.first + step / 16f
                val y = sampleWaveY(x)
                assertTrue("x=$x", y.isFinite())
                assertEquals("direction at x=$x", direction, y.compareTo(previous))
                if (direction == 0) assertEquals(40f, y, 0f)
                previous = y
            }
        }
    }

    @Test fun joinsAdjacentSegmentsWithContinuousSlope() {
        val delta = 1f / 1024
        for ((x, y) in vertices.drop(1).dropLast(1)) {
            val left = (y - sampleWaveY(x - delta)) / delta
            val right = (sampleWaveY(x + delta) - y) / delta
            assertEquals("slope at x=$x", left, right, .25f)
        }
    }
}
