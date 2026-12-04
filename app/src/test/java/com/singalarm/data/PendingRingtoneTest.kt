package com.singalarm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PendingRingtoneTest {
    private val waiting = RingtoneEdit.Background("request", "song", "original")
    private val draft = Alarm(ringUri = "original", singing = true)

    @Test fun completionBeforeSaveUsesTarget() {
        assertEquals("song", waiting.effectiveUri(draft, null, true, "default"))
    }

    @Test fun waitingUsesAudibleDefault() {
        assertEquals("default", waiting.effectiveUri(draft, null, false, "default"))
        assertEquals("", waiting.effectiveUri(draft, null, false, SILENT_RING_URI))
    }

    @Test fun unchangedSelectionMergesCompletionIntoOlderDraft() {
        val latest = draft.copy(ringUri = "song", revision = 2)
        assertEquals("song", RingtoneEdit.Keep.effectiveUri(draft, latest, false, ""))
        assertEquals("original", RingtoneEdit.Select.effectiveUri(draft, latest, false, ""))
    }
}
