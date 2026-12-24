package com.singalarm.analysis

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.nio.file.Files
import com.singalarm.audio.MelodyTemplate
import com.singalarm.data.TrackStatus

class AnalysisJobsTest {
    @Test fun interruptedWriteCleanupPreservesPublishedTemplateAndSource() {
        val dir = Files.createTempDirectory("analysis-test").toFile()
        try {
            val template = MelodyTemplate(ShortArray(MelodyTemplate.FRAME), floatArrayOf(220f))
            val published = dir.resolve("song.sat")
            template.save(published)
            val stale = dir.resolve("melody-interrupted.tmp").apply { writeText("partial") }
            val source = dir.resolve("original.wav").apply { writeText("source") }
            val unrelated = dir.resolve("other.tmp").apply { writeText("keep") }
            cleanInterruptedWrites(dir)
            cleanInterruptedWrites(dir)
            assertFalse(stale.exists())
            assertArrayEquals(template.pitches, MelodyTemplate.load(published).pitches, 0f)
            assertEquals("source", source.readText())
            assertEquals("keep", unrelated.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun failedAtomicReplacementCleansItsTemporaryFile() {
        val dir = Files.createTempDirectory("publish-test").toFile()
        try {
            val occupied = dir.resolve("song.sat").apply { mkdir() }
            occupied.resolve("existing").writeText("keep")
            val result = runCatching {
                MelodyTemplate(ShortArray(MelodyTemplate.FRAME), floatArrayOf(220f)).save(occupied)
            }
            assertTrue(result.isFailure)
            assertEquals(listOf(occupied), dir.listFiles()!!.toList())
            assertEquals("keep", occupied.resolve("existing").readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun waitingJobCanCancelWhileTwoDecodersRun() = runBlocking {
        withTimeout(5000) {
            val queue = AnalysisQueue(Dispatchers.Default)
            val entered = Channel<String>(Channel.UNLIMITED)
            val release = CompletableDeferred<Unit>()
            val running = AtomicInteger()
            val peak = AtomicInteger()
            val statuses = mutableListOf<String>()
            suspend fun submit(key: String) = queue.submit(key, false, { true }, { state, _ ->
                if (key == "queued") statuses.add(state)
            }, {
                peak.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                entered.send(key)
                release.await()
                running.decrementAndGet()
                val publish: suspend () -> Unit = {}
                publish
            })
            val a = submit("a")
            val b = submit("b")
            assertEquals(setOf("a", "b"), setOf(entered.receive(), entered.receive()))
            val queued = submit("queued")
            queued.cancelAndJoin()
            release.complete(Unit)
            joinAll(a, b)
            assertEquals(2, peak.get())
            assertEquals(TrackStatus.UNANALYZED, statuses.last())
            assertFalse(statuses.contains(TrackStatus.FAILED))
            assertTrue(entered.tryReceive().isFailure)
        }
    }

    @Test fun decoderObservesCancellationAndOnlyCurrentExistingTrackCanPublish() = runBlocking {
        withTimeout(5000) {
            val queue = AnalysisQueue(Dispatchers.IO)
            for (action in listOf("cancel", "replace", "delete")) {
                var exists = true
                val entered = CompletableDeferred<Unit>()
                val states = mutableListOf<String>()
                val old = queue.submit(action, false, { exists }, { state, _ -> states.add(state) }, { cancelled ->
                    entered.complete(Unit)
                    while (!cancelled()) Thread.sleep(1)
                    val publish: suspend () -> Unit = { states.add("旧代次就绪") }
                    publish
                })
                entered.await()
                when (action) {
                    "cancel" -> queue.cancel(action)
                    "replace" -> queue.submit(action, true, { exists }, { state, _ -> states.add(state) }, {
                        val publish: suspend () -> Unit = { states.add(TrackStatus.READY) }
                        publish
                    }).join()
                    "delete" -> queue.remove(action) { exists = false }
                }
                old.join()
                assertFalse(states.contains("旧代次就绪"))
                assertFalse(states.contains(TrackStatus.FAILED))
                assertEquals(action == "cancel", states.contains(TrackStatus.UNANALYZED))
                assertEquals(action == "replace", states.contains(TrackStatus.READY))
            }
        }
    }

    @Test fun missingRowSkipsCompletedDecode() = runBlocking {
        val queue = AnalysisQueue(Dispatchers.Default)
        var exists = true
        var published = false
        queue.submit("deleted", false, { exists }, { _, _ -> }, {
            exists = false
            val publish: suspend () -> Unit = { published = true }
            publish
        }).join()
        assertFalse(published)
    }
}
