package com.singalarm.data

import com.singalarm.audio.MelodyTemplate
import com.singalarm.audio.StreamingSingingMatcher
import com.singalarm.ui.TrackMenuAction
import com.singalarm.ui.TrackMenuGroup
import com.singalarm.ui.buildTrackMenuGroups
import com.singalarm.ui.isDeletableTrack
import com.singalarm.ui.orderLibraryTracks
import com.singalarm.ui.pinyinInitial
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinRingtonesTest {

    @Test fun builtinNamesShareInitialXWithDistinctFirstCharacters() {
        val names = BuiltinRingtones.all.map { it.name }
        assertEquals(listOf("序拍", "旋击", "星步"), names)
        assertEquals(3, names.map { it.first() }.toSet().size)
        for (name in names) {
            assertEquals("Expected X initial for $name", "X", pinyinInitial(name))
        }
    }

    @Test fun defaultBuiltinIsXupaiWhenUserHasNotSetDefault() {
        assertEquals(BUILTIN_XUPAI_URI, BuiltinRingtones.default.uri)
        assertEquals("序拍", BuiltinRingtones.default.name)
        assertEquals(BUILTIN_XUPAI_URI, BuiltinRingtones.effectiveDefaultUri(""))
        assertEquals(BUILTIN_XUPAI_URI, BuiltinRingtones.effectiveDefaultUri("   "))
        assertEquals("content://music/1", BuiltinRingtones.effectiveDefaultUri("content://music/1"))
        assertEquals(BuiltinRingtones.default, BuiltinRingtones.resolveOrDefault(""))
        assertEquals("旋击", BuiltinRingtones.resolveOrDefault(BUILTIN_XUANJI_URI)?.name)
        assertEquals("星步", BuiltinRingtones.resolveOrDefault(BUILTIN_XINGBU_URI)?.name)
    }

    @Test fun builtinTracksAreReadyProtectedAndGroupedUnderX() {
        val builtinTracks = BuiltinRingtones.tracks()
        assertEquals(3, builtinTracks.size)
        for (track in builtinTracks) {
            assertEquals(TrackStatus.READY, track.status)
            assertFalse(isDeletableTrack(track))
            assertEquals(
                listOf(TrackMenuGroup.USE to listOf(TrackMenuAction.DEFAULT, TrackMenuAction.TRIAL)),
                buildTrackMenuGroups(track)
            )
        }

        val userTrack = Track("content://music/1", "晨风", "就绪")
        assertTrue(isDeletableTrack(userTrack))

        val ordered = orderLibraryTracks(builtinTracks + userTrack, BuiltinRingtones.effectiveDefaultUri(""))
        assertEquals(BUILTIN_XUPAI_URI, ordered.pinnedDefault?.uri)
        val xSection = ordered.sections.firstOrNull { it.letter == "X" }
        assertNotNull(xSection)
        assertEquals(setOf("旋击", "星步"), xSection!!.tracks.map { it.name }.toSet())
    }

    @Test fun bundledSatTemplatesLoadAndInitializeSingingMatcher() {
        val assetDir = File("src/main/assets")
        assertTrue("Expected assets dir at ${assetDir.absolutePath}", assetDir.isDirectory)
        for (item in BuiltinRingtones.all) {
            val file = File(assetDir, item.templateAsset)
            assertTrue("Missing template ${file.absolutePath}", file.isFile)
            val template = MelodyTemplate.load(file)
            assertTrue(template.pitches.any { it > 0f })
            val matcher = StreamingSingingMatcher(template, volume = 40, difficulty = 50, durationMs = 10_000L)
            assertEquals(0L, matcher.totalSamples)
        }
    }

    @Test fun invalidatedSingingAlarmAllowsEnablingWithDefaultOrBuiltinRingtone() {
        val afterRemoval = Alarm(id = 7L, ringUri = "", singing = true, enabled = true, revision = 3L)
        assertFalse(
            shouldBlockInvalidatedSingingSave(
                alarmRevision = 3L,
                invalidatedRevision = 2L,
                current = afterRemoval,
                trackStatus = null
            )
        )

        val explicitBuiltin = afterRemoval.copy(ringUri = BUILTIN_XUPAI_URI)
        assertFalse(
            shouldBlockInvalidatedSingingSave(
                alarmRevision = 3L,
                invalidatedRevision = 2L,
                current = explicitBuiltin,
                trackStatus = null
            )
        )

        val unanalyzedCustom = afterRemoval.copy(ringUri = "content://music/42")
        assertTrue(
            shouldBlockInvalidatedSingingSave(
                alarmRevision = 3L,
                invalidatedRevision = 2L,
                current = unanalyzedCustom,
                trackStatus = TrackStatus.UNANALYZED
            )
        )

        assertTrue(
            shouldBlockInvalidatedSingingSave(
                alarmRevision = 2L,
                invalidatedRevision = 2L,
                current = afterRemoval,
                trackStatus = null
            )
        )
    }

    @Test fun legacyPracticeRingtoneMigratesToXupaiPreservingAlarmState() {
        val practiceUri = "file:///data/user/0/com.singalarm/files/$LEGACY_PRACTICE_TRACK_FILE_NAME"
        assertTrue(isLegacyPracticeUri(practiceUri))
        assertFalse(isLegacyPracticeUri(BUILTIN_XUPAI_URI))
        assertFalse(isLegacyPracticeUri("content://music/1"))

        val singingAlarm = Alarm(id = 11L, ringUri = practiceUri, enabled = true, singing = true, revision = 4L)
        val migrated = singingAlarm.migrateLegacyPracticeRingtone()
        assertNotNull(migrated)
        assertEquals(BUILTIN_XUPAI_URI, migrated!!.ringUri)
        assertTrue(migrated.enabled)
        assertTrue(migrated.singing)
        assertEquals(5L, migrated.revision)

        val customAlarm = Alarm(id = 12L, ringUri = "content://music/9", enabled = true, singing = true, revision = 2L)
        assertEquals(null, customAlarm.migrateLegacyPracticeRingtone())
    }
}
