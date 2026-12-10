package com.singalarm.data

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateClipFileTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyDirectPrivateAudioPathsCanBeReleased() {
        val clips = folder.newFolder("clips")
        val clip = clips.resolve("owned.m4a")
        val external = folder.newFile("external.m4a")
        assertEquals(clip.canonicalFile, privateClipFile(clips, clip.toURI().toString()))
        for (path in listOf(external, clips.resolve("../external.m4a"), clips.resolve("owned.m4a.tmp"))) {
            assertNull(privateClipFile(clips, path.toURI().toString()))
        }
        assertNull(privateClipFile(clips, "content://library/1"))
        val link = Files.createSymbolicLink(clips.resolve("link.m4a").toPath(), external.toPath())
        assertNull(privateClipFile(clips, link.toUri().toString()))
    }
}
