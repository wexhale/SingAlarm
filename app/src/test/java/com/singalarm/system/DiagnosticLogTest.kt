package com.singalarm.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiagnosticLogTest {
    private fun tempFile(name: String): File {
        val dir = Files.createTempDirectory("singalarm-diag-test").toFile()
        dir.deleteOnExit()
        return File(dir, name)
    }

    @Test
    fun sanitizerRedactsSensitiveKeysAndFlattensNewlines() {
        val sanitized = DiagnosticSanitizer.sanitizeDetails(
            mapOf(
                "id" to 7L,
                "label" to "Secret morning meeting",
                "ringUri" to "content://media/external/audio/123",
                "filePath" to "/storage/emulated/0/song.mp3",
                "msg" to "line1\nline2\rline3"
            )
        )
        assertEquals("7", sanitized["id"])
        assertEquals("<redacted>", sanitized["label"])
        assertEquals("<redacted>", sanitized["ringUri"])
        assertEquals("<redacted>", sanitized["filePath"])
        assertEquals("line1 | line2 line3", sanitized["msg"])
    }

    @Test
    fun storeAppendsReadsTruncatesAndClears() {
        val file = tempFile("events.log")
        val store = DiagnosticLogStore(file, maxBytes = 1024, trimTargetBytes = 600)

        repeat(40) { idx ->
            store.append(
                level = DiagnosticLevel.INFO,
                category = "scheduler",
                event = "arm_ok",
                details = mapOf("seq" to idx, "payload" to "x".repeat(32)),
                timestampMillis = 1_700_000_000_000L + idx * 1000L
            )
        }

        val stats = store.stats()
        assertTrue("Expected log file to stay bounded, got ${stats.sizeBytes}", stats.sizeBytes <= 1024L)
        val lines = store.readLines(100)
        assertTrue(lines.any { it.contains("truncated older diagnostic logs") })
        assertTrue(lines.last().contains("seq=39"))

        store.clear()
        assertEquals(0, store.stats().entryCount)
        assertEquals(0L, store.stats().sizeBytes)
        assertTrue(store.readLines().isEmpty())
    }

    @Test
    fun reportBuilderIncludesAllSectionsAndUserNote() {
        val report = DiagnosticReportBuilder.build(
            generatedAt = "2026-12-25 10:30:00+08:00",
            issueTag = DiagnosticIssueTag.LOCKSCREEN_NOT_FULLSCREEN,
            userNote = "Locked at 23:00\nDid not wake screen",
            deviceLines = listOf("Brand: HONOR", "Android: 15 (SDK 35)"),
            permissionLines = listOf("fullScreenIntent: GRANTED", "isBackgroundRestricted: true"),
            exitReasonLines = listOf("2026-12-25 06:00:00+08:00 reason=FREEZER status=0 importance=400 pss=50MB rss=80MB"),
            logLines = listOf("2026-12-25 07:00:00.123+08:00 [INFO] [receiver] fire_received id=1 delayMs=150")
        )

        assertTrue(report.contains("# SingAlarm Diagnostic Report"))
        assertTrue(report.contains("- IssueTag: lockscreen_not_fullscreen"))
        assertTrue(report.contains("- UserNote: Locked at 23:00 | Did not wake screen"))
        assertTrue(report.contains("## Device & ROM"))
        assertTrue(report.contains("Brand: HONOR"))
        assertTrue(report.contains("## Permissions & System Restrictions"))
        assertTrue(report.contains("isBackgroundRestricted: true"))
        assertTrue(report.contains("## Historical Process Exit Reasons"))
        assertTrue(report.contains("reason=FREEZER"))
        assertTrue(report.contains("## Event Timeline (1)"))
        assertTrue(report.contains("fire_received id=1 delayMs=150"))
    }

    @Test
    fun manifestContainsFileProviderAndNoInternetPermission() {
        val manifest = File("src/main/AndroidManifest.xml").takeIf { it.exists() }
            ?: File("app/src/main/AndroidManifest.xml")
        val content = manifest.readText(Charsets.UTF_8)
        assertFalse("Manifest must not request INTERNET permission", content.contains("android.permission.INTERNET"))
        assertTrue("Manifest must register FileProvider", content.contains("androidx.core.content.FileProvider"))
    }

    @Test
    fun sanitizerRedactsEmbeddedPathsAndPreservesCrashStack() {
        val longStack = (1..20).joinToString(" | ") { "at com.singalarm.Sample.fn$it(Sample.kt:$it)" }
        val sanitized = DiagnosticSanitizer.sanitizeDetails(
            mapOf(
                "errMsg" to "Cannot open content://media/external/audio/99 or /storage/emulated/0/Music/a.mp3",
                "isRinging" to true,
                "stack" to longStack
            )
        )
        assertFalse(sanitized["errMsg"]!!.contains("content://media"))
        assertFalse(sanitized["errMsg"]!!.contains("/storage/emulated"))
        assertEquals("true", sanitized["isRinging"])
        assertTrue("Crash stack should not be truncated to 240 chars", sanitized["stack"]!!.length > 400)
    }

    @Test
    fun storeHandlesConcurrentAppendsAndReads() {
        val file = tempFile("concurrent.log")
        val store = DiagnosticLogStore(file, maxBytes = 64 * 1024)
        val threads = (0 until 4).map { tid ->
            Thread {
                repeat(50) { i ->
                    store.append(DiagnosticLevel.INFO, "t$tid", "evt", mapOf("i" to i))
                    if (i % 10 == 0) store.readLines(20)
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(200, store.stats().entryCount)
    }
}
