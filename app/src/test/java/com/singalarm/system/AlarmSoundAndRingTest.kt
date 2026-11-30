package com.singalarm.system

import com.singalarm.data.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import org.junit.Assert.*
import org.junit.Test

class AlarmSoundAndRingTest {
    private val song = "content://music/42"

    private class RecordingOutput(val focusGranted: Boolean = true) : RingOutput {
        val calls = mutableListOf<String>()
        override fun startVibration() { calls += "vibrate" }
        override fun stopVibration() { calls += "cancel" }
        override fun requestFocus(): Boolean {
            calls += "focus"
            return focusGranted
        }
        override fun abandonFocus() { calls += "abandon" }
        override fun startAudio(type: AlarmSoundType, uri: String, hasFocus: Boolean) {
            calls += "audio/$type/$uri/$hasFocus"
        }
        override fun stopAudio() { calls += "stop" }
    }

    @Test fun defaultAlarmRequestsFocusAndStartsDefaultAudio() {
        val output = RecordingOutput()
        RingSoundController(output).start(Alarm(vibration = false))
        assertEquals(listOf("focus", "audio/SYSTEM_DEFAULT//true"), output.calls)
    }

    @Test fun silentSessionEndsBeforeCustomSingingSessionStarts() {
        val output = RecordingOutput()
        val silent = Alarm(ringUri = SILENT_RING_URI, singing = true).normalizeForRinging()
        assertFalse(silent.singing)
        RingSoundController(output).apply { start(silent); release() }
        assertEquals(listOf("vibrate", "cancel"), output.calls)

        val custom = Alarm(ringUri = song, singing = true, vibration = false).normalizeForRinging()
        assertTrue(custom.singing)
        RingSoundController(output).apply { start(custom); release() }
        assertEquals(listOf("vibrate", "cancel", "focus", "audio/CUSTOM_AUDIO/$song/true",
            "cancel", "stop", "abandon"), output.calls)
    }

    @Test fun silentWithVibrationDisabledStillCancelsOnRelease() {
        val output = RecordingOutput()
        RingSoundController(output).apply {
            start(Alarm(ringUri = SILENT_RING_URI, vibration = false))
            release()
        }
        assertEquals(listOf("cancel"), output.calls)
    }

    @Test fun deniedFocusIsReleasedOnlyOnce() {
        val output = RecordingOutput(focusGranted = false)
        RingSoundController(output).apply {
            start(Alarm(vibration = false))
            release()
            release()
        }
        assertEquals(listOf("focus", "audio/SYSTEM_DEFAULT//false", "cancel", "stop", "abandon", "cancel"), output.calls)
    }

    @Test fun serializedAlarmsRetainTheirConfigurationAndSoundType() {
        for ((uri, type) in listOf("" to AlarmSoundType.SYSTEM_DEFAULT, "  " to AlarmSoundType.SYSTEM_DEFAULT,
            song to AlarmSoundType.CUSTOM_AUDIO, SILENT_RING_URI to AlarmSoundType.SILENT)) {
            val original = Alarm(id = 17, ringUri = uri, singing = true)
            val bytes = ByteArrayOutputStream()
            ObjectOutputStream(bytes).use { it.writeObject(original) }
            val restored = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() as Alarm }
            assertEquals(original, restored)
            assertEquals(type, restored.soundType)
            assertEquals(type != AlarmSoundType.SILENT, restored.normalizeForRinging().singing)
        }
    }

    @Test fun blankLegacyUrisAndSilentSentinelHaveDistinctLabels() {
        val tracks = listOf(Track(song, "练习曲", "就绪"))
        for (uri in listOf("", "   ", "\t\n")) {
            assertEquals(AlarmSoundType.SYSTEM_DEFAULT, resolveAlarmSoundType(uri))
            assertEquals("系统闹钟铃声", ringtoneDisplayName(uri, tracks))
        }
        assertEquals("静音（仅震动）", ringtoneDisplayName("singalarm://silent", tracks))
        assertEquals("练习曲", ringtoneDisplayName(song, tracks))
        assertEquals("自定义铃声", ringtoneDisplayName(song, emptyList()))
    }
}
