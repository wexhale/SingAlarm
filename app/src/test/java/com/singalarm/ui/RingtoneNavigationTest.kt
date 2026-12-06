package com.singalarm.ui

import com.singalarm.data.Alarm
import com.singalarm.data.SILENT_RING_URI
import com.singalarm.data.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class RingtoneNavigationTest {
    @Test fun libraryReturnsToItsOrigin() {
        for (page in listOf("闹钟铃声", "默认铃声", "设置")) {
            assertEquals(page, resolveLibraryBackTarget(page))
        }
        assertEquals("设置", resolveLibraryBackTarget("编辑闹钟"))
    }

    @Test fun deletionPreservesOtherEditsAndRequiresAnAvailableDefault() {
        val tracks = listOf(Track("backup", "备用", "就绪"))
        val draft = Alarm(hour = 9, ringUri = "deleted", singing = true)
        assertEquals(draft.copy(ringUri = "backup"), reconcileDraftRingUri(draft, tracks, "backup"))
        assertEquals(draft.copy(ringUri = ""), reconcileDraftRingUri(draft, tracks, "missing"))
        assertEquals(draft.copy(ringUri = SILENT_RING_URI, singing = false),
            reconcileDraftRingUri(draft, tracks, SILENT_RING_URI))
        for (uri in listOf("backup", "", SILENT_RING_URI)) {
            val valid = draft.copy(ringUri = uri, singing = false)
            assertEquals(valid, reconcileDraftRingUri(valid, tracks, "missing"))
        }
    }

    @Test fun libraryHeaderUsesMatchesOrSelectedCount() {
        assertEquals("共 3 首", libraryHeaderCountText(false, 3, 1))
        assertEquals("已选 1 首", libraryHeaderCountText(true, 3, 1))
    }
}
