package com.singalarm.analysis

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AnalysisJobsTest {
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
            assertEquals("未分析", statuses.last())
            assertFalse(statuses.contains("分析失败"))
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
                        val publish: suspend () -> Unit = { states.add("就绪") }
                        publish
                    }).join()
                    "delete" -> queue.remove(action) { exists = false }
                }
                old.join()
                assertFalse(states.contains("旧代次就绪"))
                assertFalse(states.contains("分析失败"))
                assertEquals(action == "cancel", states.contains("未分析"))
                assertEquals(action == "replace", states.contains("就绪"))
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
