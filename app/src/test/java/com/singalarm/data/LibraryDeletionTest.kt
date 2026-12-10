package com.singalarm.data

import org.junit.Assert.*
import org.junit.Test

class LibraryDeletionTest {
    @Test fun clipCleanupDeletesPublishedAndTemporaryFilesOnlyForSelectedClip() {
        val directory = java.nio.file.Files.createTempDirectory("library-deletion").toFile()
        try {
            val files = listOf("one.m4a", "one.m4a.tmp", "one.sat", "one.sat.tmp", "two.m4a", "two.sat")
            files.forEach { directory.resolve(it).writeText("test") }
            val clip = directory.resolve("one.m4a")
            deleteLibraryFile(directory.resolve("one.sat"))
            releaseLibraryMedia(clip.toURI().toString(), null, false, clip) { error("private clip grant") }
            assertEquals(setOf("two.m4a", "two.sat"), directory.list()!!.toSet())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun privateAudioIsKeptWhileActiveOrTrackedAndSourceRemovalIsIndependent() {
        val file = java.io.File.createTempFile("clip", ".m4a")
        try {
            val uri = file.toURI().toString()
            var grants = 0
            fun release(target: String, active: String?, tracked: Boolean) =
                releaseLibraryMedia(target, active, tracked, file.takeIf { target == uri }) { grants++ }
            assertTrue(release("content://music/original", null, false))
            assertEquals(1, grants)
            assertFalse(release(uri, uri, false))
            assertTrue(release(uri, null, true))
            assertTrue(file.exists())
            assertTrue(release(uri, null, false))
            assertFalse(file.exists())
            assertTrue(release(uri, null, false))
            assertTrue(release("file:///foreign/audio", null, false))
            assertEquals(1, grants)
        } finally {
            file.delete()
        }
    }

    @Test fun committedIntentSurvivesEachInterruption() = kotlinx.coroutines.runBlocking {
        for (stop in 0..2) {
            var revision = 1
            var regular = true
            var nap = true
            var pending = true
            suspend fun replay(interrupt: Int) {
                replayLibraryDeletion(true, {
                    check(interrupt != 0)
                    if (revision == 1) revision++
                    check(interrupt != 1)
                }, {
                    regular = false
                    check(interrupt != 2)
                    nap = false
                }, { check(!regular && !nap && revision == 2) }, { pending = false })
            }
            assertTrue(runCatching { replay(stop) }.isFailure)
            assertTrue(pending)
            replay(-1)
            assertFalse(pending)
        }
    }

    @Test fun lockedReplayOnlyCancelsAppointments() = kotlinx.coroutines.runBlocking {
        var cancelled = false
        replayLibraryDeletion(false, { error("credential storage") }, { cancelled = true },
            { error("Room sync") }, { error("must retain intent") })
        assertTrue(cancelled)
    }

    private val singing = Alarm(id = 4, ringUri = "song", singing = true, label = "晨练")

    @Test fun consumedSingleAppearsOnlyWhileRingingOrAwaitingNap() {
        val consumed = singing.copy(enabled = false)
        assertNull(consumed.deletionImpact(false, false))
        assertFalse(consumed.deletionImpact(false, true)!!.willClose)
        assertTrue(consumed.deletionImpact(true, false)!!.cancelNap)
        assertTrue(consumed.copy(pendingPermission = true).deletionImpact(false, false)!!.willClose)
    }

    @Test fun analysisDeletionPreservesConfiguration() {
        assertEquals(singing.copy(enabled = false, revision = 2), singing.afterLibraryDeletion("song", false))
        assertNull(singing.copy(singing = false).afterLibraryDeletion("song", false))
        assertNull(singing.afterLibraryDeletion("other", true))
    }

    @Test fun removalAlsoInvalidatesDisabledAndPendingRows() {
        val pending = singing.copy(enabled = false, pendingPermission = true)
        assertEquals(pending.copy(pendingPermission = false, revision = 2, ringUri = ""),
            pending.afterLibraryDeletion("song", true))
        val ordinary = singing.copy(singing = false)
        assertEquals(ordinary.copy(ringUri = "", revision = 2), ordinary.afterLibraryDeletion("song", true))
    }
}
