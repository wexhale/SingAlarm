package com.singalarm.system

import com.singalarm.data.Alarm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveRingSession(
    val sessionId: String,          // e.g. "ring:$at:$alarmId"
    val alarmId: Long,
    val revision: Long,
    val label: String,
    val ringUri: String,
    val singing: Boolean,
    val targetSeconds: Int,
    val durationSeconds: Int,
    val snoozeSeconds: Int,
    val snoozeCount: Int,
    val currentSnoozeCount: Int,
    val canSnooze: Boolean,
    val accumulatedMs: Long,
    val soundStatus: RingSoundStatus, // PLAYING / PAUSED_FOCUS_LOSS / WAITING_DELAYED_FOCUS / SILENT / FALLBACK_DEFAULT / FAILED
    val isOriginalAudio: Boolean,
    val isCompleted: Boolean,
    val startedAtMillis: Long,
    val singingStarted: Boolean = false,
    val microphoneActive: Boolean = false,
    val singingMessage: String = ""
)

enum class RingSoundStatus { PLAYING, PAUSED_FOCUS_LOSS, WAITING_DELAYED_FOCUS, SILENT, FALLBACK_DEFAULT, FAILED }
enum class AudioFocusResult { GRANTED, DELAYED, FAILED }

data class RingQueueRecord(
    val sessionKey: String,
    val alarmSnapshot: Alarm,
    val tries: Int,
    val remainingDurationMs: Long,
    val accumulatedMs: Long,
    val endEpochFallback: Long
)

object RingSessionBus {
    private val current = MutableStateFlow<ActiveRingSession?>(null)
    val activeSession = current.asStateFlow()

    fun publish(session: ActiveRingSession?) {
        current.value = session
    }
}
