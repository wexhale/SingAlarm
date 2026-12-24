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

    private class RecordingOutput(var result: AudioFocusResult = AudioFocusResult.GRANTED) : RingOutput {
        val calls = mutableListOf<String>()
        override fun startVibration() { calls += "vibrate" }
        override fun stopVibration() { calls += "cancel" }
        override fun requestFocus(): AudioFocusResult {
            calls += "focus"
            return result
        }
        override fun abandonFocus() { calls += "abandon" }
        override fun startAudio(type: AlarmSoundType, uri: String) {
            calls += "audio/$type/$uri"
        }
        override fun stopAudio() { calls += "stop" }
    }

    @Test fun defaultAlarmRequestsFocusAndStartsDefaultAudio() {
        val output = RecordingOutput()
        RingSoundController(output).start(Alarm(vibration = false))
        assertEquals(listOf("focus", "audio/SYSTEM_DEFAULT/"), output.calls)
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
        assertEquals(listOf("vibrate", "cancel", "focus", "audio/CUSTOM_AUDIO/$song",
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

    @Test fun deniedFocusPlaysAndReleasesOnlyAudio() {
        val output = RecordingOutput(AudioFocusResult.FAILED)
        RingSoundController(output).apply {
            assertEquals(RingSoundStatus.PLAYING, start(Alarm(vibration = false)))
            release()
            release()
        }
        assertEquals(listOf("focus", "audio/SYSTEM_DEFAULT/", "cancel", "stop"), output.calls)
    }

    @Test fun foregroundRetryAcquiresFocusOnce() {
        val output = RecordingOutput(AudioFocusResult.FAILED)
        RingSoundController(output).apply {
            start(Alarm(vibration = false))
            output.result = AudioFocusResult.GRANTED
            assertEquals(RingSoundStatus.PLAYING, retryFocusIfNeeded())
            assertNull(retryFocusIfNeeded())
            focusChanged(false)
            assertNull(retryFocusIfNeeded())
            release()
            assertNull(retryFocusIfNeeded())
        }
        assertEquals(2, output.calls.count { it == "focus" })
        assertEquals(1, output.calls.count { it == "abandon" })
    }

    @Test fun delayedFocusDoesNotOpenAudio() {
        val output = RecordingOutput(AudioFocusResult.DELAYED)
        RingSoundController(output).apply {
            assertEquals(RingSoundStatus.WAITING_DELAYED_FOCUS, start(Alarm(vibration = false)))
            assertNull(retryFocusIfNeeded())
            release()
            release()
        }
        assertEquals(listOf("focus", "cancel", "abandon"), output.calls)
    }

    @Test fun badHeadAndDuplicateDoNotHideSimultaneousAlarms() {
        val first = queueRecord(Alarm(id = 2), 99, 0)
        val second = queueRecord(Alarm(id = 11), 99, 1)
        val json = ScheduleIndexCodec.encodeQueue(listOf(second, first, first.copy(tries = 2)))
            .replaceFirst("[", "[{},")
        assertEquals(listOf(first, second), orderedQueue(ScheduleIndexCodec.decodeQueue(json)))
    }

    @Test fun delayedAndLostFocusFreezeTimeAndStaleCallbacksCannotResumeIt() {
        val duration = SessionDuration("new", 5000)
        assertEquals(5000L, duration.update("new", false, 0))
        assertEquals(5000L, duration.update("new", true, 60000))
        assertEquals(3500L, duration.update("new", false, 61500))
        assertNull(duration.update("old", true, 62000))
        assertEquals(3500L, duration.update("new", true, 120000))
        assertEquals(0L, duration.update("new", false, 123500))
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
            assertEquals("序拍", ringtoneDisplayName(uri, tracks))
        }
        assertEquals("静音（仅震动）", ringtoneDisplayName("singalarm://silent", tracks))
        assertEquals("序拍", ringtoneDisplayName(BUILTIN_XUPAI_URI, emptyList()))
        assertEquals("旋击", ringtoneDisplayName(BUILTIN_XUANJI_URI, emptyList()))
        assertEquals("星步", ringtoneDisplayName(BUILTIN_XINGBU_URI, emptyList()))
        assertEquals("练习曲", ringtoneDisplayName(song, tracks))
        assertEquals("自定义铃声", ringtoneDisplayName(song, emptyList()))
    }

    @Test fun customSongTitleLookupOnlyTargetsImportedAudioAndPrefersLibraryName() {
        assertFalse(needsCustomSongTitleLookup(""))
        assertFalse(needsCustomSongTitleLookup(SILENT_RING_URI))
        assertFalse(needsCustomSongTitleLookup(BUILTIN_XUPAI_URI))
        assertFalse(needsCustomSongTitleLookup("file:///files/${PracticeTrack.FILE_NAME}"))
        assertTrue(needsCustomSongTitleLookup(song))

        assertEquals("千_20210219085959", selectRingSongTitle("千_20210219085959", "元数据标题", "自定义铃声"))
        assertEquals("元数据标题", selectRingSongTitle("  ", "元数据标题", "自定义铃声"))
        assertEquals("自定义铃声", selectRingSongTitle(null, "", "自定义铃声"))
    }
}
