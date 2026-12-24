package com.singalarm.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.singalarm.R
import com.singalarm.data.AlarmDao
import com.singalarm.data.Track
import com.singalarm.data.TrackStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class ImportItem(val name: String, val track: Track?, val added: Boolean = false)

internal fun audioDocumentId(authority: String?, documentId: String): Long? =
    if (authority == "com.android.providers.media.documents" && documentId.startsWith("audio:"))
        documentId.substringAfter(':').toLongOrNull() else null

private fun scannedUri(ctx: Context, uri: Uri): String? {
    val documentId = optional { DocumentsContract.getDocumentId(uri) }.orEmpty()
    val id = audioDocumentId(uri.authority, documentId)
        ?: optional { MediaStore.getMediaUri(ctx, uri)?.let(ContentUris::parseId) }
        ?: return null
    return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
}

internal data class ImportBatch(val items: List<ImportItem>) {
    val selection get() = items.singleOrNull()?.track
    val pinned get() = if (items.size > 1) items.mapNotNull { it.track?.uri }.distinct() else emptyList()
    val failures get() = items.filter { it.track == null }.map { it.name }
}

private fun <T> optional(read: () -> T): T? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal suspend fun importDocuments(ctx: Context, dao: AlarmDao, uris: List<Uri>): ImportBatch =
    withContext(Dispatchers.IO) {
        val resolver = ctx.contentResolver
        ImportBatch(uris.mapIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            val name = optional {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: ctx.getString(R.string.library_file_fallback_name, index + 1)
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(ctx, uri, null)
                    check((0 until extractor.trackCount).any {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    })
                } finally {
                    extractor.release()
                }
                val key = uri.toString()
                val existing = dao.track(key) ?: scannedUri(ctx, uri)?.let { dao.track(it) }
                if (existing != null) ImportItem(name, existing) else {
                    val (artist, duration) = readAudioMetadata(ctx, uri)
                    val track = Track(key, name.substringBeforeLast('.').ifBlank { name }, TrackStatus.UNANALYZED,
                        artist = artist, durationMs = duration)
                    val added = dao.addTrack(track) != -1L
                    ImportItem(name, if (added) track else dao.track(key), added)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ImportItem(name, null)
            }
        })
    }
