package com.singalarm.ui

import com.singalarm.data.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class RingtoneGroupsTest {
    @Test fun searchFiltersBothGroupsByNameAndClearRestoresAllTracks() {
        val tracks = listOf(
            Track("1", "Z-Song", "就绪"), Track("2", "Song demo", "分析中"),
            Track("3", "a-song", "就绪"), Track("song-uri", "录音0730", "未分析")
        )
        val results = groupRingtones(tracks, " sOnG ")
        assertEquals(listOf(true, false), results.keys.toList())
        assertEquals(listOf("3", "1"), results.getValue(true).map { it.uri })
        assertEquals(listOf("2"), results.getValue(false).map { it.uri })
        assertEquals(setOf(false), groupRingtones(tracks, "0730").keys)
        assertEquals(emptySet<Boolean>(), groupRingtones(tracks, "xyz").keys)
        assertEquals(4, groupRingtones(tracks, "").values.flatten().size)
    }
}
