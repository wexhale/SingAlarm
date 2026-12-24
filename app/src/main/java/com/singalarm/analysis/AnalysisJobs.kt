package com.singalarm.analysis

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.singalarm.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import java.util.concurrent.ConcurrentHashMap

internal class AnalysisQueue(dispatcher: CoroutineDispatcher) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val permits = Semaphore(2)
    private val mutex = Mutex()
    private val active = ConcurrentHashMap<String, Pair<Long, Job>>()
    private var generation = 0L

    suspend fun submit(
        uri: String, replace: Boolean, exists: suspend () -> Boolean,
        status: suspend (String, String) -> Unit,
        analyze: suspend (() -> Boolean) -> (suspend () -> Unit),
        cleanup: () -> Unit = {}
    ): Job = mutex.withLock {
        active[uri]?.second?.let { if (!replace) return@withLock it else it.cancel() }
        val id = ++generation
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var finished = false
            try {
                mutex.withLock {
                    if (active[uri]?.first != id || !exists()) return@launch
                    status(TrackStatus.QUEUED, "")
                }
                permits.withPermit {
                    mutex.withLock {
                        if (active[uri]?.first != id || !exists()) return@launch
                        status(TrackStatus.ANALYZING, "")
                    }
                    val publish = analyze { !isActive || active[uri]?.first != id }
                    mutex.withLock {
                        ensureActive()
                        if (active[uri]?.first == id && exists()) {
                            publish()
                            finished = true
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutex.withLock {
                    ensureActive()
                    if (active[uri]?.first == id && exists()) status(TrackStatus.FAILED, TrackErrorCode.normalize(e.message ?: TrackErrorCode.READ_AUDIO_FAILED))
                    finished = true
                }
            } finally {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (active[uri]?.first == id) {
                            try {
                                if (!finished && exists()) status(TrackStatus.UNANALYZED, "")
                            } finally {
                                active.remove(uri)
                                cleanup()
                            }
                        }
                    }
                }
            }
        }
        active[uri] = id to job
        job
    }

    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun cancel(uri: String) {
        val job = mutex.withLock { active[uri]?.second?.also { it.cancel() } }
        job?.join()
    }

    suspend fun remove(uri: String, delete: suspend () -> Unit) = mutex.withLock {
        active.remove(uri)?.second?.cancel()
        delete()
    }
}

internal object TrackAnalysis {
    private val queue = AnalysisQueue(Dispatchers.IO)
    val progress = MutableStateFlow<Map<String, Int>>(emptyMap())

    suspend fun submit(ctx: Context, dao: AlarmDao, track: Track): Job {
            val uri = track.uri
            return queue.submit(uri, false, exists = {
                dao.track(uri) != null
            }, status = { state, detail ->
                dao.putTrack(track.copy(status = state, detail = detail))
            }, analyze = { cancelled ->
                val source = Uri.parse(uri)
                val metadata = MediaMetadataRetriever().use { info ->
                    try {
                        info.setDataSource(ctx, source)
                        track.copy(artist = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                            durationMs = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: track.durationMs)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        track
                    }
                }
                val template = SongAnalyzer.analyze(ctx, source, cancelled) { percent ->
                    progress.update { if (cancelled()) it else it + (uri to percent) }
                }
                val publish: suspend () -> Unit = {
                    template.save(Prefs.template(ctx, uri))
                    dao.putTrack(metadata.copy(status = TrackStatus.READY, detail = ""))
                }
                publish
            }, cleanup = { progress.update { it - uri } })
    }

    suspend fun <T> exclusive(block: suspend () -> T): T = queue.exclusive(block)

    suspend fun cancel(uri: String) = queue.cancel(uri)

    suspend fun delete(ctx: Context, dao: AlarmDao, uri: String) = queue.remove(uri) {
        dao.deleteTrack(uri)
        Prefs.template(ctx, uri).delete()
        progress.update { it - uri }
    }
}
