package com.singalarm.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class PendingRingtone(
    @PrimaryKey val alarmId: Long,
    val requestId: String,
    val targetUri: String,
    val previousUri: String
)

@Entity
data class ScheduleSync(@PrimaryKey val alarmId: Long, val revision: Long)

sealed interface RingtoneEdit {
    data object Keep : RingtoneEdit
    data object Select : RingtoneEdit
    data class Background(val requestId: String, val targetUri: String, val previousUri: String) : RingtoneEdit
}

internal fun RingtoneEdit.effectiveUri(draft: Alarm, latest: Alarm?, ready: Boolean, defaultUri: String) =
    when (this) {
        RingtoneEdit.Keep -> latest?.ringUri ?: draft.ringUri
        RingtoneEdit.Select -> draft.ringUri
        is RingtoneEdit.Background -> if (ready) targetUri else defaultUri.takeUnless { it == SILENT_RING_URI }.orEmpty()
    }
