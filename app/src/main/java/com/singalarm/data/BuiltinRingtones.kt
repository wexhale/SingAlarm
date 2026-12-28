package com.singalarm.data

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.room.withTransaction
import com.singalarm.R
import com.singalarm.audio.MelodyTemplate
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

const val BUILTIN_RING_PREFIX = "singalarm://builtin/"
const val BUILTIN_XUPAI_URI = "${BUILTIN_RING_PREFIX}xupai"
const val BUILTIN_XUANJI_URI = "${BUILTIN_RING_PREFIX}xuanji"
const val BUILTIN_XINGBU_URI = "${BUILTIN_RING_PREFIX}xingbu"
const val DEFAULT_BUILTIN_RING_URI = BUILTIN_XUPAI_URI
const val BUILTIN_ARTIST_LABEL = "BUILTIN"

internal const val LEGACY_PRACTICE_TRACK_FILE_NAME = "singalarm-practice.wav"
private const val LEGACY_PRACTICE_CLEANED_KEY = "legacyPracticeCleaned"

internal fun isLegacyPracticeUri(uri: String): Boolean = uri.endsWith("/$LEGACY_PRACTICE_TRACK_FILE_NAME")

internal fun Alarm.migrateLegacyPracticeRingtone(): Alarm? =
    if (isLegacyPracticeUri(ringUri)) copy(ringUri = BUILTIN_XUPAI_URI, revision = revision + 1) else null

data class BuiltinRingtone(
    val uri: String,
    val name: String,
    @StringRes val nameResId: Int,
    @RawRes val rawResId: Int,
    val templateAsset: String,
    val durationMs: Long
) {
    fun displayName(context: Context): String = context.getString(nameResId)

    fun toTrack(): Track = Track(
        uri = uri,
        name = name,
        status = TrackStatus.READY,
        detail = "",
        artist = BUILTIN_ARTIST_LABEL,
        durationMs = durationMs
    )
}

object BuiltinRingtones {
    val default = BuiltinRingtone(
        uri = BUILTIN_XUPAI_URI,
        name = "序拍",
        nameResId = R.string.ringtone_builtin_xupai,
        rawResId = R.raw.ring_xupai,
        templateAsset = "builtin_ringtones/ring_xupai.sat",
        durationMs = 7869L
    )

    val all: List<BuiltinRingtone> = listOf(
        default,
        BuiltinRingtone(
            uri = BUILTIN_XUANJI_URI,
            name = "旋击",
            nameResId = R.string.ringtone_builtin_xuanji,
            rawResId = R.raw.ring_xuanji,
            templateAsset = "builtin_ringtones/ring_xuanji.sat",
            durationMs = 7742L
        ),
        BuiltinRingtone(
            uri = BUILTIN_XINGBU_URI,
            name = "星步",
            nameResId = R.string.ringtone_builtin_xingbu,
            rawResId = R.raw.ring_xingbu,
            templateAsset = "builtin_ringtones/ring_xingbu.sat",
            durationMs = 7559L
        )
    )

    private val byUri: Map<String, BuiltinRingtone> = all.associateBy { it.uri }

    fun isBuiltinUri(uri: String): Boolean = uri in byUri

    fun find(uri: String): BuiltinRingtone? = byUri[uri]

    fun displayName(context: Context, uri: String): String? = find(uri)?.displayName(context)

    fun artistLabel(context: Context): String = context.getString(R.string.ringtone_builtin_artist)

    fun resolveOrDefault(uri: String): BuiltinRingtone? = when {
        uri.isBlank() -> default
        else -> byUri[uri]
    }

    fun isBuiltinOrDefault(uri: String): Boolean = uri.isBlank() || uri in byUri

    fun effectiveDefaultUri(savedDefaultUri: String): String =
        savedDefaultUri.takeIf { it.isNotBlank() } ?: DEFAULT_BUILTIN_RING_URI

    fun tracks(): List<Track> = all.map { it.toTrack() }

    fun applyDataSource(context: Context, player: MediaPlayer, uri: String): Boolean {
        val item = resolveOrDefault(uri) ?: return false
        val afd = context.resources.openRawResourceFd(item.rawResId) ?: return false
        afd.use {
            player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
        }
        return true
    }

    fun loadTemplate(context: Context, uri: String): MelodyTemplate? {
        val item = resolveOrDefault(uri) ?: return null
        return runCatching {
            context.assets.open(item.templateAsset).use { MelodyTemplate.load(it) }
        }.getOrNull()
    }

    fun copyTemplateTo(context: Context, uri: String, target: File): Boolean {
        val item = resolveOrDefault(uri) ?: return false
        return runCatching {
            val parent = target.absoluteFile.parentFile!!
            parent.mkdirs()
            val temp = File.createTempFile("melody-", ".tmp", parent)
            try {
                context.assets.open(item.templateAsset).use { input ->
                    temp.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
            true
        }.getOrDefault(false)
    }

    suspend fun ensureSeeded(context: Context, dao: AlarmDao) {
        for (item in all) {
            val expected = item.toTrack()
            val existing = dao.track(item.uri)
            if (existing != expected) {
                dao.putTrack(expected)
            }
            val templateFile = Prefs.template(context, item.uri)
            val valid = templateFile.isFile && runCatching { MelodyTemplate.load(templateFile) }.isSuccess
            if (!valid) {
                if (!copyTemplateTo(context, item.uri, templateFile)) {
                    throw IOException("无法初始化内置铃声模板：${item.name}")
                }
            }
        }
    }

    suspend fun migrateLegacyPracticeTrack(context: Context) {
        val prefs = Prefs.shared(context)
        if (prefs.getBoolean(LEGACY_PRACTICE_CLEANED_KEY, false)) return

        val store = Store.get(context)
        val dao = store.dao()
        val legacyFile = File(context.filesDir, LEGACY_PRACTICE_TRACK_FILE_NAME)
        val legacyUri = Uri.fromFile(legacyFile).toString()

        val practiceTrackUris = dao.tracks().first()
            .map { it.uri }
            .filter(::isLegacyPracticeUri)
        val migratedAlarms = mutableListOf<Alarm>()

        store.withTransaction {
            for (alarm in dao.alarms()) {
                alarm.migrateLegacyPracticeRingtone()?.let { migrated ->
                    dao.putAlarm(migrated)
                    dao.markSync(ScheduleSync(migrated.id, migrated.revision))
                    migratedAlarms += migrated
                }
            }
            for (pending in dao.pendingRingtones()) {
                if (isLegacyPracticeUri(pending.targetUri) || isLegacyPracticeUri(pending.previousUri)) {
                    dao.clearPending(pending.alarmId)
                }
            }
            for (uri in dao.libraryRequests().filter(::isLegacyPracticeUri)) {
                dao.clearLibrary(uri)
            }
            for (uri in practiceTrackUris) {
                dao.deleteTrack(uri)
            }
        }

        if (migratedAlarms.isNotEmpty()) {
            val repository = AlarmRepository(context)
            for (alarm in migratedAlarms) {
                repository.synchronize(alarm)
            }
        }

        val allPracticeUris = buildSet {
            add(legacyUri)
            addAll(practiceTrackUris)
            prefs.getString("ringUri", "")?.takeIf(::isLegacyPracticeUri)?.let(::add)
            prefs.getString("defaultAnalysisUri", "")?.takeIf(::isLegacyPracticeUri)?.let(::add)
        }
        for (uri in allPracticeUris) {
            runCatching { deleteLibraryFile(Prefs.template(context, uri)) }
        }
        runCatching { deleteLibraryFile(legacyFile) }
        runCatching {
            context.filesDir.listFiles { file ->
                file.isFile && file.name.startsWith("practice-") && file.name.endsWith(".wav")
            }?.forEach { it.delete() }
        }

        val editor = prefs.edit().putBoolean(LEGACY_PRACTICE_CLEANED_KEY, true)
        if (isLegacyPracticeUri(prefs.getString("ringUri", "").orEmpty())) {
            editor.putString("ringUri", "")
        }
        if (isLegacyPracticeUri(prefs.getString("defaultAnalysisUri", "").orEmpty())) {
            editor.remove("defaultAnalysisId").remove("defaultAnalysisUri")
        }
        editor.commit()
    }
}
