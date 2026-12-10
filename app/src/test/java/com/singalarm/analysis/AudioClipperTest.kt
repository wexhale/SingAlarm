package com.singalarm.analysis

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

class AudioClipperTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun selectionStartsAtFirstFrameInRangeAndExcludesEnd() {
        val bytes = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder())
        bytes.asShortBuffer().put(shortArrayOf(90, 91, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
        bytes.position(4)
        val result = clippedPcm(bytes, 2, false, 1000, 100_000, 100_001, 103_000)
        assertArrayEquals(shortArrayOf(3, 4, 5, 6), result)
    }

    @Test fun disjointBufferProducesNoSamples() {
        val bytes = ByteBuffer.allocate(1024)
        assertEquals(0, clippedPcm(bytes, 1, false, 44100, 0, 12_000, 20_000).size)
        bytes.clear()
        assertEquals(0, clippedPcm(bytes, 1, false, 44100, 20_000, 0, 20_000).size)
    }

    @Test fun floatConversionClampsAndHandlesNan() {
        val bytes = ByteBuffer.allocate(20).order(ByteOrder.nativeOrder())
        bytes.asFloatBuffer().put(floatArrayOf(-2f, 2f, -0.5f, 0.5f, Float.NaN))
        assertArrayEquals(shortArrayOf(-32768, 32767, -16384, 16384, 0),
            clippedPcm(bytes, 1, true, 48000, 0, 0, 1000))
    }

    @Test fun mixesExtraChannelsWithoutOverflow() {
        val bytes = ByteBuffer.allocate(10).order(ByteOrder.nativeOrder())
        bytes.asShortBuffer().put(shortArrayOf(32767, -32768, 32767, -32768, 0))
        assertArrayEquals(shortArrayOf(21844, -32768), clippedPcm(bytes, 5, false, 48000, 0, 0, 1000))
        assertEquals(ClipEncoding(48000, 2, 128000), clipEncoding(48000, 5))
        assertEquals(ClipEncoding(44100, 1, 128000), clipEncoding(44100, 1))
    }

    @Test fun publishesOnlyCompletedOutput() {
        val file = folder.root.resolve("test.m4a")
        assertEquals(500L, publishClip(file) { temp ->
            temp.writeText("audio")
            assertFalse(file.exists())
            500L
        })
        assertEquals("audio", file.readText())
        assertEquals(listOf(file), folder.root.listFiles()!!.toList())
    }

    @Test fun recoveryPreservesActiveExportAndRemovesInterruptedWrite() {
        val directory = folder.root.resolve("clips")
        val file = directory.resolve("first.m4a")
        publishClip(file) { temp ->
            temp.writeText("audio")
            val stale = directory.resolve("old.m4a.tmp").apply { writeText("partial") }
            cleanInterruptedClips(directory)
            assertFalse(stale.exists())
            assertTrue(temp.exists())
            500
        }
        assertEquals("audio", file.readText())
    }

    @Test fun cancellationAndEmptyOutputLeaveNoFiles() {
        val file = folder.root.resolve("test.m4a")
        val failure = runCatching {
            publishClip(file) { it.writeText("partial"); throw CancellationException() }
        }
        assertTrue(failure.exceptionOrNull() is CancellationException)
        assertTrue(folder.root.listFiles()!!.isEmpty())
        assertTrue(runCatching { publishClip(file) { it.createNewFile(); 0 } }.isFailure)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun renameFailureRemovesTemporaryOutput() {
        val occupied = folder.newFolder("test.m4a")
        assertTrue(runCatching { publishClip(occupied) { it.writeText("audio"); 1000 } }.isFailure)
        assertEquals(listOf(occupied), folder.root.listFiles()!!.toList())
    }
}
