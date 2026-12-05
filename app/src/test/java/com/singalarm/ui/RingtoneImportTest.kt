package com.singalarm.ui

import com.singalarm.data.Track
import org.junit.Assert.*
import org.junit.Test

class RingtoneImportTest {
    private val saved = Track("scan/12", "同名", "就绪")
    private val existing = ImportItem("同名.mp3", saved)
    private val failed = ImportItem("损坏.wav", null)

    @Test fun mediaDocumentUsesScannerIdOnlyForSystemAudio() {
        assertEquals(12L, audioDocumentId("com.android.providers.media.documents", "audio:12"))
        assertNull(audioDocumentId("another.provider", "audio:12"))
        assertNull(audioDocumentId("com.android.providers.media.documents", "image:12"))
    }

    @Test fun singleExistingReturnsAnalyzedRow() {
        assertSame(saved, ImportBatch(listOf(existing)).selection)
    }

    @Test fun partialSuccessPinsWithoutSelecting() {
        val batch = ImportBatch(listOf(existing, failed))
        assertNull(batch.selection)
        assertEquals(listOf(saved.uri), batch.pinned)
        assertEquals(listOf("损坏.wav"), batch.failures)
    }

    @Test fun sameNameKeepsDistinctUrisInPickerOrder() {
        val second = existing.copy(track = saved.copy(uri = "doc/44"))
        val batch = ImportBatch(listOf(second, existing, second))
        assertEquals(listOf("doc/44", "scan/12"), batch.pinned)
    }

    @Test fun cancellationAndFailureKeepSelection() {
        for (items in listOf(emptyList(), listOf(failed))) {
            assertNull(ImportBatch(items).selection)
            assertTrue(ImportBatch(items).pinned.isEmpty())
        }
    }
}
