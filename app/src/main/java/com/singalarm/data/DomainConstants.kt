package com.singalarm.data

import android.content.Context
import com.singalarm.R

object AlarmRepeat {
    const val ONCE = "ONCE"
    const val DAILY = "DAILY"
    const val WEEKDAYS = "WEEKDAYS"
    const val WEEKENDS = "WEEKENDS"
    const val CUSTOM = "CUSTOM"
    const val INTERVAL_DAYS = "INTERVAL_DAYS"

    fun normalize(raw: String): String = when (raw) {
        ONCE, "仅一次", "单次" -> ONCE
        DAILY, "每天" -> DAILY
        WEEKDAYS, "工作日" -> WEEKDAYS
        WEEKENDS, "周末" -> WEEKENDS
        CUSTOM, "自定义" -> CUSTOM
        INTERVAL_DAYS, "每隔N天" -> INTERVAL_DAYS
        else -> raw
    }

    fun isOnce(raw: String): Boolean = normalize(raw) == ONCE
}

object TrackStatus {
    const val UNANALYZED = "UNANALYZED"
    const val QUEUED = "QUEUED"
    const val ANALYZING = "ANALYZING"
    const val READY = "READY"
    const val FAILED = "FAILED"

    fun normalize(raw: String): String = when (raw) {
        UNANALYZED, "未分析" -> UNANALYZED
        QUEUED, "等待分析" -> QUEUED
        ANALYZING, "分析中" -> ANALYZING
        READY, "就绪" -> READY
        FAILED, "分析失败" -> FAILED
        else -> raw
    }

    fun isReady(raw: String): Boolean = normalize(raw) == READY
    fun isFailed(raw: String): Boolean = normalize(raw) == FAILED
    fun isUnanalyzed(raw: String): Boolean = normalize(raw) == UNANALYZED
    fun isBusy(raw: String): Boolean = normalize(raw).let { it == QUEUED || it == ANALYZING }
    fun isAnalyzing(raw: String): Boolean = normalize(raw) == ANALYZING
    fun isQueued(raw: String): Boolean = normalize(raw) == QUEUED
}

object TrackErrorCode {
    const val NO_AUDIO_TRACK = "ERR_NO_AUDIO_TRACK"
    const val UNSUPPORTED_SAMPLE_FORMAT = "ERR_UNSUPPORTED_SAMPLE_FORMAT"
    const val UNSUPPORTED_PCM = "ERR_UNSUPPORTED_PCM"
    const val SONG_TOO_LONG = "ERR_SONG_TOO_LONG"
    const val SONG_TOO_SHORT = "ERR_SONG_TOO_SHORT"
    const val READ_AUDIO_FAILED = "ERR_READ_AUDIO_FAILED"
    const val DURATION_UNREADABLE = "ERR_DURATION_UNREADABLE"
    const val NO_STABLE_MELODY = "ERR_NO_STABLE_MELODY"

    fun normalize(raw: String): String = when (raw) {
        NO_AUDIO_TRACK, "文件中没有音轨" -> NO_AUDIO_TRACK
        UNSUPPORTED_SAMPLE_FORMAT, "不支持此采样格式" -> UNSUPPORTED_SAMPLE_FORMAT
        UNSUPPORTED_PCM, "不支持此 PCM 编码" -> UNSUPPORTED_PCM
        SONG_TOO_LONG, "请选择 15 分钟以内的歌曲" -> SONG_TOO_LONG
        SONG_TOO_SHORT, "歌曲过短，无法提取旋律" -> SONG_TOO_SHORT
        READ_AUDIO_FAILED, "无法读取音频" -> READ_AUDIO_FAILED
        DURATION_UNREADABLE, "无法读取音轨时长" -> DURATION_UNREADABLE
        NO_STABLE_MELODY, "无法提取稳定旋律，请更换歌曲" -> NO_STABLE_MELODY
        else -> raw
    }

    fun resolveMessage(context: Context, raw: String): String = when (normalize(raw)) {
        NO_AUDIO_TRACK -> context.getString(R.string.error_no_audio_track)
        UNSUPPORTED_SAMPLE_FORMAT -> context.getString(R.string.error_unsupported_sample_format)
        UNSUPPORTED_PCM -> context.getString(R.string.error_unsupported_pcm)
        SONG_TOO_LONG -> context.getString(R.string.error_song_too_long)
        SONG_TOO_SHORT -> context.getString(R.string.error_song_too_short)
        READ_AUDIO_FAILED -> context.getString(R.string.error_read_audio_failed)
        DURATION_UNREADABLE -> context.getString(R.string.error_duration_unreadable)
        NO_STABLE_MELODY -> context.getString(R.string.error_no_stable_melody)
        else -> raw
    }
}
