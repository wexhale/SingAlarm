package com.singalarm.system

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

enum class DiagnosticLevel { INFO, WARN, ERROR, CRASH }

enum class DiagnosticIssueTag(val code: String) {
    LOCKSCREEN_NOT_FULLSCREEN("lockscreen_not_fullscreen"),
    BACKGROUND_NO_RING("background_no_ring"),
    SINGING_MIC_ISSUE("singing_mic_issue"),
    CRASH("crash"),
    OTHER("other")
}

data class DiagnosticLogStats(
    val entryCount: Int,
    val sizeBytes: Long
)

internal object DiagnosticSanitizer {
    private val blockedKeyTokens = listOf("label", "uri", "path", "file", "title", "audio", "song", "track", "ringuri", "ringpath", "ringtone")
    private val sensitiveValuePattern = Regex(
        """(content://[^\s"',;)]+|file://[^\s"',;)]+|/(?:storage|sdcard|data/user|data/data)/[^\s"',;)]+)""",
        RegexOption.IGNORE_CASE
    )

    fun sanitizeValue(value: String, maxLen: Int = 240): String {
        val redacted = sensitiveValuePattern.replace(value, "<redacted-path>")
        val singleLine = redacted
            .replace("\r", " ")
            .replace("\n", " | ")
            .trim()
        return if (singleLine.length <= maxLen) singleLine else singleLine.take(maxLen) + "…"
    }

    fun sanitizeDetails(details: Map<String, Any?>): Map<String, String> = buildMap {
        for ((rawKey, rawValue) in details) {
            val key = rawKey.trim()
            if (key.isEmpty()) continue
            val lower = key.lowercase()
            if (blockedKeyTokens.any { lower.contains(it) }) {
                put(key, "<redacted>")
            } else {
                val maxLen = if (lower == "stack") 3000 else 240
                put(key, sanitizeValue(rawValue?.toString().orEmpty(), maxLen))
            }
        }
    }
}

internal class DiagnosticLogStore(
    private val file: File,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val trimTargetBytes: Int = (maxBytes * 0.7f).toInt()
) {
    companion object {
        const val DEFAULT_MAX_BYTES = 512 * 1024
        private val formatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSXXX").withZone(ZoneId.systemDefault())
    }

    private val lock = Any()

    fun append(
        level: DiagnosticLevel,
        category: String,
        event: String,
        details: Map<String, Any?> = emptyMap(),
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        val sanitized = DiagnosticSanitizer.sanitizeDetails(details)
        val suffix = if (sanitized.isEmpty()) "" else {
            " " + sanitized.entries.joinToString(" ") { (k, v) -> "$k=$v" }
        }
        val ts = formatter.format(Instant.ofEpochMilli(timestampMillis))
        val safeCat = DiagnosticSanitizer.sanitizeValue(category, 32)
        val safeEvent = DiagnosticSanitizer.sanitizeValue(event, 80)
        val line = "$ts [${level.name}] [$safeCat] $safeEvent$suffix\n"
        synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                file.appendText(line, Charsets.UTF_8)
                trimIfNeededLocked()
            }
        }
    }

    fun readLines(limit: Int = 200): List<String> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        runCatching {
            val all = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            if (limit <= 0 || all.size <= limit) all else all.takeLast(limit)
        }.getOrDefault(emptyList())
    }

    fun stats(): DiagnosticLogStats = synchronized(lock) {
        if (!file.exists()) return DiagnosticLogStats(0, 0L)
        runCatching {
            val lines = file.readLines(Charsets.UTF_8).count { it.isNotBlank() }
            DiagnosticLogStats(lines, file.length())
        }.getOrDefault(DiagnosticLogStats(0, 0L))
    }

    fun clear() = synchronized(lock) {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    private fun trimIfNeededLocked() {
        if (!file.exists() || file.length() <= maxBytes) return
        val lines = file.readLines(Charsets.UTF_8)
        var bytes = 0
        val kept = ArrayDeque<String>()
        for (i in lines.lastIndex downTo 0) {
            val line = lines[i]
            val lineBytes = line.toByteArray(Charsets.UTF_8).size + 1
            if (kept.isNotEmpty() && bytes + lineBytes > trimTargetBytes) break
            kept.addFirst(line)
            bytes += lineBytes
        }
        val marker = "--- truncated older diagnostic logs ---\n"
        val content = buildString {
            append(marker)
            for (line in kept) {
                append(line)
                append('\n')
            }
        }
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }
}

internal object DiagnosticReportBuilder {
    fun build(
        generatedAt: String,
        issueTag: DiagnosticIssueTag,
        userNote: String,
        deviceLines: List<String>,
        permissionLines: List<String>,
        exitReasonLines: List<String>,
        logLines: List<String>
    ): String = buildString {
        appendLine("# SingAlarm Diagnostic Report")
        appendLine()
        appendLine("- GeneratedAt: $generatedAt")
        appendLine("- IssueTag: ${issueTag.code}")
        val trimmedNote = DiagnosticSanitizer.sanitizeValue(userNote, 500)
        if (trimmedNote.isNotEmpty()) {
            appendLine("- UserNote: $trimmedNote")
        }
        appendLine()
        appendLine("## Device & ROM")
        if (deviceLines.isEmpty()) appendLine("- (unavailable)")
        else deviceLines.forEach { appendLine("- $it") }
        appendLine()
        appendLine("## Permissions & System Restrictions")
        if (permissionLines.isEmpty()) appendLine("- (unavailable)")
        else permissionLines.forEach { appendLine("- $it") }
        appendLine()
        appendLine("## Historical Process Exit Reasons")
        if (exitReasonLines.isEmpty()) appendLine("- (none)")
        else exitReasonLines.forEach { appendLine("- $it") }
        appendLine()
        appendLine("## Event Timeline (${logLines.size})")
        if (logLines.isEmpty()) {
            appendLine("(empty)")
        } else {
            logLines.forEach { appendLine(it) }
        }
    }
}

object DiagnosticLog {
    private const val PREFS_NAME = "diagnostic_log_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val LOG_DIR = "diagnostics"
    private const val LOG_FILE = "events.log"
    private const val EXPORT_DIR = "diagnostics"
    private val crashInstalled = AtomicBoolean(false)
    private val storeCache = java.util.concurrent.ConcurrentHashMap<String, DiagnosticLogStore>()

    private fun dpContext(context: Context): Context =
        context.applicationContext?.createDeviceProtectedStorageContext()
            ?: context.createDeviceProtectedStorageContext()

    private fun prefs(context: Context) =
        dpContext(context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun store(context: Context): DiagnosticLogStore {
        val logFile = File(File(dpContext(context).filesDir, LOG_DIR), LOG_FILE)
        val key = runCatching { logFile.canonicalPath }.getOrDefault(logFile.absolutePath)
        return storeCache.getOrPut(key) { DiagnosticLogStore(logFile) }
    }

    fun isEnabled(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(KEY_ENABLED, true)
    }.getOrDefault(true)

    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
        if (enabled) {
            record(context, DiagnosticLevel.INFO, "diag", "logging_enabled", mapOf("sdk" to Build.VERSION.SDK_INT))
        }
    }

    fun record(
        context: Context,
        level: DiagnosticLevel,
        category: String,
        event: String,
        details: Map<String, Any?> = emptyMap()
    ) {
        if (!isEnabled(context)) return
        store(context).append(level, category, event, details)
    }

    fun recordError(
        context: Context,
        category: String,
        event: String,
        error: Throwable,
        details: Map<String, Any?> = emptyMap()
    ) {
        val merged = buildMap<String, Any?> {
            putAll(details)
            put("errType", error::class.java.simpleName)
            put("errMsg", error.message.orEmpty())
        }
        record(context, DiagnosticLevel.ERROR, category, event, merged)
    }

    fun installCrashHandler(context: Context) {
        if (!crashInstalled.compareAndSet(false, true)) return
        val appCtx = dpContext(context)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                if (isEnabled(appCtx)) {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val stackLines = sw.toString().lines().take(18).joinToString(" | ")
                    store(appCtx).append(
                        level = DiagnosticLevel.CRASH,
                        category = "crash",
                        event = "uncaught_exception",
                        details = mapOf(
                            "thread" to thread.name,
                            "errType" to throwable::class.java.name,
                            "errMsg" to throwable.message.orEmpty(),
                            "stack" to stackLines
                        )
                    )
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun readLines(context: Context, limit: Int = 200): List<String> =
        store(context).readLines(limit)

    fun stats(context: Context): DiagnosticLogStats =
        store(context).stats()

    fun clear(context: Context) {
        store(context).clear()
    }

    fun buildReport(
        context: Context,
        issueTag: DiagnosticIssueTag = DiagnosticIssueTag.OTHER,
        userNote: String = "",
        maxLogLines: Int = 300
    ): String {
        val now = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
        val snapshot = DiagnosticSnapshot.collect(context)
        return DiagnosticReportBuilder.build(
            generatedAt = now,
            issueTag = issueTag,
            userNote = userNote,
            deviceLines = snapshot.deviceLines,
            permissionLines = snapshot.permissionLines,
            exitReasonLines = snapshot.exitReasonLines,
            logLines = readLines(context, maxLogLines)
        )
    }

    fun exportReportFile(context: Context, reportText: String): File {
        val dir = File(context.cacheDir, EXPORT_DIR)
        dir.mkdirs()
        // Remove previous exported reports so cache stays tidy.
        dir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.startsWith("singalarm-diagnostic-")) old.delete()
        }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.now())
        val out = File(dir, "singalarm-diagnostic-$stamp.txt")
        out.writeText(reportText, Charsets.UTF_8)
        return out
    }
}
