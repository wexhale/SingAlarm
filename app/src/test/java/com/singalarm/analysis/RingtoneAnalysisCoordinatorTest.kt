package com.singalarm.analysis

import com.singalarm.data.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class RingtoneAnalysisCoordinatorTest {
    private class Storage : AnalysisStorage {
        var selectedDefault = "A"
        var background: DefaultRequest? = null
        override fun pendingDefault() = background
        override fun writeDefault(selected: String?, pending: DefaultRequest?) {
            if (selected != null) selectedDefault = selected
            background = pending
        }
        var row = Track("song", "Song", "未分析")
        val requests = mutableMapOf<Long, PendingRingtone>()
        val saved = mutableMapOf<Long, String>()
        var libraryOwner = false
        var starts = 0
        var resolutions = 0
        var cleaned = false
        var discarded = false
        lateinit var worker: CompletableJob

        override suspend fun clean() { cleaned = true }
        override suspend fun tracks() = listOf(row)
        override suspend fun track(uri: String) = row.takeIf { it.uri == uri && !discarded }
        override suspend fun discardClip(uri: String) {
            check(uri == row.uri && !discarded && (!::worker.isInitialized || !worker.isActive))
            discarded = true
        }
        override suspend fun rename(uri: String, name: String) { row = row.copy(name = name) }
        override suspend fun reset(track: Track) { row = track.copy(status = "未分析") }
        override suspend fun ready(track: Track) = track.status == "就绪"
        override suspend fun submit(track: Track): Job {
            check(cleaned)
            starts++
            row = track.copy(status = "分析中")
            worker = Job()
            return worker
        }
        override suspend fun cancel(uri: String) { worker.cancelAndJoin() }
        override suspend fun library() = if (libraryOwner) listOf(row.uri) else emptyList()
        override suspend fun request(track: Track, restart: Boolean) { libraryOwner = true }
        override suspend fun clearLibrary(uri: String) { libraryOwner = false }
        override suspend fun pending() = requests.values.toList()
        override suspend fun resolve(id: Long, requestId: String, success: Boolean) {
            val pending = requests[id]?.takeIf { it.requestId == requestId } ?: return
            resolutions++
            saved[id] = if (success) pending.targetUri else pending.previousUri
            requests.remove(id)
        }
        override suspend fun save(alarm: Alarm, edit: RingtoneEdit): Boolean {
            if (edit is RingtoneEdit.Background && row.status != "就绪") {
                requests[alarm.id] = PendingRingtone(alarm.id, edit.requestId, edit.targetUri, edit.previousUri)
                saved[alarm.id] = ""
            } else {
                saved[alarm.id] = (edit as? RingtoneEdit.Background)?.targetUri ?: alarm.ringUri
                requests.remove(alarm.id)
            }
            return true
        }
        override suspend fun delete(id: Long) { requests.remove(id); saved.remove(id) }
        fun finish(status: String) {
            row = row.copy(status = status)
            worker.complete()
        }
    }

    @Test fun discardCancelsOrCleansFailedClipAndIsIdempotent() = runBlocking {
        for (failed in listOf(false, true)) {
            val storage = Storage()
            storage.row = storage.row.copy(sourceUri = "original")
            val coordinator = RingtoneAnalysisCoordinator(storage)
            coordinator.registerDraft("draft", "song")
            coordinator.startDefault("song")
            coordinator.startLibrary("song")
            if (failed) storage.finish("分析失败")
            coordinator.discardNewClip("song")
            coordinator.discardNewClip("song")
            assertTrue(storage.discarded)
            assertFalse(storage.libraryOwner)
            assertNull(coordinator.defaultRequest.value)
            assertTrue(coordinator.draftStates.value.isEmpty())
            if (!failed) assertTrue(storage.worker.isCancelled)
        }
    }

    @Test fun readyClipsAndOriginalsSurviveDiscardAndAnyTrackCanBeRenamed() = runBlocking {
        val storage = Storage()
        val coordinator = RingtoneAnalysisCoordinator(storage)
        coordinator.discardNewClip("song")
        assertFalse(storage.discarded)
        coordinator.renameTrack("song", "new")
        assertEquals("new", storage.row.name)
        storage.row = storage.row.copy(sourceUri = "original", status = "就绪")
        coordinator.discardNewClip("song")
        assertFalse(storage.discarded)
        assertTrue(runCatching { coordinator.renameTrack("song", "  ") }.isFailure)
        coordinator.renameTrack("song", "  Clip  ")
        assertEquals("Clip", storage.row.name)
    }

    @Test fun selectDefaultRejectsUnanalyzedTrackUntilReady() = runBlocking {
        val storage = Storage()
        val coordinator = RingtoneAnalysisCoordinator(storage)
        assertFalse(coordinator.selectDefault("song"))
        assertEquals("A", storage.selectedDefault)
        storage.row = storage.row.copy(status = "分析失败")
        assertFalse(coordinator.selectDefault("song"))
        assertEquals("A", storage.selectedDefault)
        storage.row = storage.row.copy(status = "就绪")
        assertTrue(coordinator.selectDefault("song"))
        assertEquals("song", storage.selectedDefault)
        assertTrue(coordinator.selectDefault(""))
        assertEquals("", storage.selectedDefault)
    }

    @Test fun foregroundFailureRetryAndConfirmationAreRequestScoped() = runBlocking {
        val storage = Storage()
        val coordinator = RingtoneAnalysisCoordinator(storage)
        coordinator.startDefault("song")
        val first = coordinator.defaultRequest.value!!.id
        storage.finish("分析失败")
        coordinator.recover()
        assertEquals(DraftAnalysisState.FAILED, coordinator.defaultRequest.value?.state)
        coordinator.startDefault("song", first)
        val retry = coordinator.defaultRequest.value!!.id
        assertNotEquals(first, retry)
        storage.finish("就绪")
        coordinator.recover()
        coordinator.cancelDefault(first)
        coordinator.confirmDefault(first)
        assertEquals("A", storage.selectedDefault)
        coordinator.confirmDefault(retry)
        assertEquals("song", storage.selectedDefault)
        assertNull(coordinator.defaultRequest.value)
    }

    @Test fun restoredBackgroundOwnerSharesJobAndHonorsLaterChoice() = runBlocking {
        for (action in listOf("complete", "cancel", "select", "replace")) {
            val storage = Storage()
            storage.background = DefaultRequest("saved", "song", background = true)
            val coordinator = RingtoneAnalysisCoordinator(storage)
            coordinator.recover()
            coordinator.registerDraft("alarm", "song")
            assertEquals(1, storage.starts)
            when (action) {
                "cancel" -> coordinator.cancelDefault("saved")
                "select" -> coordinator.selectDefault("C")
                "replace" -> coordinator.startDefault("C")
            }
            assertTrue(storage.worker.isActive)
            storage.finish("就绪")
            coordinator.recover()
            assertEquals(DraftAnalysisState.READY, coordinator.draftStates.value["alarm"]?.state)
            val expected = when (action) {
                "complete" -> "song"
                "select" -> "C"
                else -> "A"
            }
            assertEquals(expected, storage.selectedDefault)
            assertNull(storage.background)
        }
    }

    @Test fun handoffPersistsRequestAndCancelKeepsPreviousSelection() = runBlocking {
        val storage = Storage()
        val coordinator = RingtoneAnalysisCoordinator(storage)
        coordinator.startDefault("song")
        val id = coordinator.defaultRequest.value!!.id
        coordinator.backgroundDefault(id)
        assertEquals(DefaultRequest(id, "song", background = true), storage.background)
        assertEquals("A", storage.selectedDefault)
        coordinator.cancelDefault(id)
        assertTrue(storage.worker.isCancelled)
        assertNull(storage.background)
        assertEquals("A", storage.selectedDefault)
    }

    @Test fun publicationBeforeAndAfterSaveConverge() = runBlocking {
        for (finishFirst in listOf(false, true)) {
            val storage = Storage()
            val coordinator = RingtoneAnalysisCoordinator(storage)
            coordinator.registerDraft("draft", "song")
            if (finishFirst) {
                storage.finish("就绪")
                coordinator.recover()
                assertEquals(DraftAnalysisState.READY, coordinator.draftStates.value["draft"]?.state)
                assertTrue(storage.saved.isEmpty())
            }
            coordinator.save(Alarm(id = 1), RingtoneEdit.Background("draft", "song", "previous"))
            if (!finishFirst) {
                assertEquals("", storage.saved[1L])
                storage.finish("就绪")
            }
            coordinator.recover()
            coordinator.recover()
            assertEquals("song", storage.saved[1L])
            assertEquals(if (finishFirst) 0 else 1, storage.resolutions)
            assertTrue(storage.requests.isEmpty())
            assertTrue(coordinator.draftStates.value.isEmpty())
        }
    }

    @Test fun cancellationIsScopedToLibraryDraftOrSavedAlarm() = runBlocking {
        val storage = Storage()
        val coordinator = RingtoneAnalysisCoordinator(storage)
        coordinator.startLibrary("song")
        for (id in 1L..2L) {
            coordinator.registerDraft("request$id", "song")
            coordinator.save(Alarm(id = id), RingtoneEdit.Background("request$id", "song", "previous"))
        }
        coordinator.cancelSaved(1, "request1")
        coordinator.cancelLibrary("song")
        assertTrue(storage.worker.isActive)
        assertEquals("previous", storage.saved[1L])
        coordinator.registerDraft("unsaved", "song")
        coordinator.deleteAlarm(2)
        assertTrue(storage.worker.isActive)
        coordinator.discardDraft("unsaved")
        assertTrue(storage.worker.isCancelled)
        RingtoneAnalysisCoordinator(storage).recover()
        assertEquals(1, storage.starts)
        assertEquals("未分析", storage.row.status)
    }

    @Test fun restartResumesSavedOwnerAndFailureRestoresPrevious() = runBlocking {
        val storage = Storage()
        storage.requests[1] = PendingRingtone(1, "saved", "song", "previous")
        storage.row = storage.row.copy(status = "分析中")
        val coordinator = RingtoneAnalysisCoordinator(storage)
        coordinator.recover()
        coordinator.registerDraft("unsaved", "song")
        assertEquals(1, storage.starts)
        storage.finish("分析失败")
        coordinator.recover()
        assertEquals("previous", storage.saved[1L])
        assertEquals(DraftAnalysisState.FAILED, coordinator.draftStates.value["unsaved"]?.state)
        coordinator.save(Alarm(id = 2), RingtoneEdit.Background("unsaved", "song", "deleted"))
        assertEquals("", storage.saved[2L])
        assertTrue(storage.requests.isEmpty())
    }
}
