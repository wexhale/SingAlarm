package com.singalarm.ui

import com.singalarm.data.RingtoneEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RingtoneAnalysisStateTest {
    @Test fun onlyExplicitHandoffTransfersDraft() {
        val request = RingRequest("song", "original")
        assertEquals(RingtoneEdit.Keep, ringtoneEdit(request, false))
        assertEquals(RingtoneEdit.Select, ringtoneEdit(null, true))
        assertEquals(RingtoneEdit.Background(request.id, "song", "original"),
            ringtoneEdit(request.copy(background = true), true))
    }

    @Test fun reopenedSavedRequestKeepsLatestRingtone() {
        val request = RingRequest("song", "original", background = true, saved = true)
        assertEquals(RingtoneEdit.Keep, ringtoneEdit(request, false))
        assertNotEquals(request.id, RingRequest(request.target, request.previous).id)
    }
}
