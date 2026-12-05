package com.singalarm.ui

import com.singalarm.data.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBatchDeletionTest {
    @Test fun searchAcrossGroupsPreservesSeparateUris() {
        val tracks = listOf(Track("1", "晨光", "就绪"), Track("2", "晨光", "分析中"), Track("3", "夜风", "等待分析"))
        assertEquals(listOf("1", "2"), matchingTracks(tracks, " 晨光 ").map { it.uri })
    }

    @Test fun retryOnlyFailuresIncludingChangedImpact() = runBlocking {
        val calls = mutableListOf<String>()
        val failed = deleteBatch(listOf("a", "b", "c", "d")) {
            calls.add(it)
            if (it == "b") error("save failed")
            it != "c"
        }
        assertEquals(listOf("a", "b", "c", "d"), calls)
        assertEquals(setOf("b", "c"), failed)
        assertEquals(emptySet<String>(), deleteBatch(failed.toList()) { true })
    }
}
