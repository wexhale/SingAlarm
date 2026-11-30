package com.singalarm.audio

import java.util.Base64
import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegacyTemplateTest {
    @get:Rule val folder = TemporaryFolder()

    // Compressed bytes from the baseline SAT1 writer, two PCM frames.
    private fun fixture() = GZIPInputStream(Base64.getDecoder().decode(
        "H4sIAAAAAAAA/wt2DDFkYGBqOH+cYRSMglEwCkYgiF7gHMPA4HyHgQEA9u8ZZBAFAAA="
    ).inputStream()).use { it.readBytes() }

    @Test fun readsBothFrames() {
        val file = folder.newFile("legacy.sat")
        file.writeBytes(fixture())
        val melody = MelodyTemplate.load(file)
        val expected = ShortArray(640)
        expected[0] = -12345
        expected[639] = 23456
        assertArrayEquals(expected, melody.reference)
        assertArrayEquals(floatArrayOf(220f, 440f), melody.pitches, 0f)
    }

    @Test fun rejectsBadHeaderAndTruncatedFrame() {
        val file = folder.newFile("broken.sat")
        file.writeBytes(fixture().apply { this[0] = 0 })
        assertThrows(IllegalArgumentException::class.java) { MelodyTemplate.load(file) }
        file.writeBytes(fixture().let { it.copyOf(it.size - 1) })
        assertThrows(IllegalArgumentException::class.java) { MelodyTemplate.load(file) }
    }
}
