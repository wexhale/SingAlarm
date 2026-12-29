package com.singalarm.ui.onboarding

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.singalarm.R
import com.singalarm.ui.AppPage
import com.singalarm.ui.SingAlarmIcons

internal const val ONBOARDING_DISABLED_ALL_KEY = "onboarding_disabled_all"
internal const val ONBOARDING_SEEN_PREFIX = "onboarding_seen_"
internal const val ONBOARDING_ALARM_CREATED_KEY = "onboarding_alarm_created"
internal const val ONBOARDING_INTRO_CONFIRMED_KEY = "onboarding_intro_confirmed"

internal enum class OnboardingPageKey(val storageKey: String) {
    ALARMS("alarms"),
    EDITOR("editor"),
    REPEAT("repeat"),
    LIBRARY("library"),
    RECOGNITION("recognition"),
    PREVIEW("preview"),
    SETTINGS("settings"),
    LABEL("label");

    val prefKey: String get() = "$ONBOARDING_SEEN_PREFIX$storageKey"
}

internal fun AppPage.toOnboardingKey(): OnboardingPageKey? = when (this) {
    AppPage.ALARMS -> OnboardingPageKey.ALARMS
    AppPage.ADD_ALARM, AppPage.EDIT_ALARM -> OnboardingPageKey.EDITOR
    AppPage.REPEAT -> OnboardingPageKey.REPEAT
    AppPage.LIBRARY -> OnboardingPageKey.LIBRARY
    AppPage.RECOGNITION -> OnboardingPageKey.RECOGNITION
    AppPage.PREVIEW -> OnboardingPageKey.PREVIEW
    AppPage.SETTINGS -> OnboardingPageKey.SETTINGS
    AppPage.FIRST_PERMISSION,
    AppPage.PERMISSIONS,
    AppPage.ABOUT,
    AppPage.ABOUT_DOC,
    AppPage.DIAGNOSTICS,
    AppPage.RING_CALENDAR -> null
}

internal data class OnboardingStepSpec(
    val stepId: String,
    val targetId: String,
    val icon: ImageVector,
    @StringRes val labelRes: Int
)

internal object OnboardingCatalog {
    // 首页
    const val TARGET_ALARMS_COUNTDOWN = "alarms_countdown"
    const val TARGET_ALARMS_FIRST_CARD = "alarms_first_card"
    const val TARGET_ALARMS_FAB = "alarms_fab"
    const val STEP_ALARMS_FAB_DRAG = "alarms_fab_drag"
    const val STEP_ALARMS_FAB_CLICK = "alarms_fab_click"

    // 新建/编辑闹钟（从上到下 12 步）
    const val TARGET_EDITOR_AM_PM = "editor_am_pm"
    const val TARGET_EDITOR_DIAL = "editor_dial"
    const val TARGET_EDITOR_REPEAT = "editor_repeat"
    const val TARGET_EDITOR_MUTE = "editor_mute"
    const val TARGET_EDITOR_RINGTONE = "editor_ringtone"
    const val TARGET_EDITOR_VIBRATION = "editor_vibration"
    const val TARGET_EDITOR_LABEL = "editor_label"
    const val TARGET_EDITOR_DURATION = "editor_duration"
    const val TARGET_EDITOR_SNOOZE = "editor_snooze"
    const val TARGET_EDITOR_SINGING = "editor_singing"
    const val TARGET_EDITOR_SINGING_DURATION = "editor_singing_duration"
    const val TARGET_EDITOR_SAVE = "editor_save"

    // 重复
    const val TARGET_REPEAT_WEEKDAYS = "repeat_weekdays"
    const val TARGET_REPEAT_CALENDAR = "repeat_calendar"

    // 铃声库
    const val TARGET_LIBRARY_IMPORT = "library_import"
    const val TARGET_LIBRARY_FIRST_TRACK = "library_first_track"

    // 识别参数
    const val TARGET_RECOGNITION_DURATION = "recognition_duration"
    const val TARGET_RECOGNITION_PITCH = "recognition_pitch"

    // 试唱练习
    const val TARGET_PREVIEW_CARD = "preview_card"

    // 标签页
    const val TARGET_LABEL_ADD = "label_add"
    const val TARGET_LABEL_LIST = "label_list"

    // 设置（从上到下 12 项逐行单独高亮）
    const val TARGET_SETTINGS_RECOGNITION = "settings_recognition"
    const val TARGET_SETTINGS_LIBRARY = "settings_library"
    const val TARGET_SETTINGS_ALARM_VOLUME = "settings_alarm_volume"
    const val TARGET_SETTINGS_VIBRATION = "settings_vibration"
    const val TARGET_SETTINGS_THEME = "settings_theme"
    const val TARGET_SETTINGS_LANGUAGE = "settings_language"
    const val TARGET_SETTINGS_SPLASH = "settings_splash"
    const val TARGET_SETTINGS_PREVIEW = "settings_preview"
    const val TARGET_SETTINGS_PERMISSIONS = "settings_permissions"
    const val TARGET_SETTINGS_DIAGNOSTICS = "settings_diagnostics"
    const val TARGET_SETTINGS_ABOUT = "settings_about"
    const val TARGET_SETTINGS_REPLAY = "settings_replay"

    fun stepsFor(pageKey: OnboardingPageKey): List<OnboardingStepSpec> = when (pageKey) {
        OnboardingPageKey.ALARMS -> listOf(
            OnboardingStepSpec(TARGET_ALARMS_COUNTDOWN, TARGET_ALARMS_COUNTDOWN, SingAlarmIcons.HourglassEmpty, R.string.onboarding_short_alarms_countdown),
            OnboardingStepSpec(TARGET_ALARMS_FIRST_CARD, TARGET_ALARMS_FIRST_CARD, SingAlarmIcons.Alarm, R.string.onboarding_short_alarms_card),
            OnboardingStepSpec(STEP_ALARMS_FAB_DRAG, TARGET_ALARMS_FAB, SingAlarmIcons.FloatingAdd, R.string.onboarding_short_alarms_fab_drag),
            OnboardingStepSpec(STEP_ALARMS_FAB_CLICK, TARGET_ALARMS_FAB, SingAlarmIcons.Add, R.string.onboarding_short_alarms_fab_click)
        )
        OnboardingPageKey.EDITOR -> listOf(
            OnboardingStepSpec(TARGET_EDITOR_AM_PM, TARGET_EDITOR_AM_PM, SingAlarmIcons.Timer, R.string.onboarding_short_editor_ampm),
            OnboardingStepSpec(TARGET_EDITOR_DIAL, TARGET_EDITOR_DIAL, SingAlarmIcons.Alarm, R.string.onboarding_short_editor_dial),
            OnboardingStepSpec(TARGET_EDITOR_REPEAT, TARGET_EDITOR_REPEAT, SingAlarmIcons.Repeat, R.string.onboarding_short_editor_repeat),
            OnboardingStepSpec(TARGET_EDITOR_MUTE, TARGET_EDITOR_MUTE, SingAlarmIcons.MusicOff, R.string.onboarding_short_editor_mute),
            OnboardingStepSpec(TARGET_EDITOR_RINGTONE, TARGET_EDITOR_RINGTONE, SingAlarmIcons.MusicNote, R.string.onboarding_short_editor_ringtone),
            OnboardingStepSpec(TARGET_EDITOR_VIBRATION, TARGET_EDITOR_VIBRATION, SingAlarmIcons.Vibration, R.string.onboarding_short_editor_vibration),
            OnboardingStepSpec(TARGET_EDITOR_LABEL, TARGET_EDITOR_LABEL, SingAlarmIcons.Label, R.string.onboarding_short_editor_label),
            OnboardingStepSpec(TARGET_EDITOR_DURATION, TARGET_EDITOR_DURATION, SingAlarmIcons.Timer, R.string.onboarding_short_editor_duration),
            OnboardingStepSpec(TARGET_EDITOR_SNOOZE, TARGET_EDITOR_SNOOZE, SingAlarmIcons.Snooze, R.string.onboarding_short_editor_snooze),
            OnboardingStepSpec(TARGET_EDITOR_SINGING, TARGET_EDITOR_SINGING, SingAlarmIcons.MicFilled, R.string.onboarding_short_editor_singing),
            OnboardingStepSpec(TARGET_EDITOR_SINGING_DURATION, TARGET_EDITOR_SINGING_DURATION, SingAlarmIcons.GraphicEq, R.string.onboarding_short_editor_singing_duration),
            OnboardingStepSpec(TARGET_EDITOR_SAVE, TARGET_EDITOR_SAVE, SingAlarmIcons.Check, R.string.onboarding_short_editor_save)
        )
        OnboardingPageKey.REPEAT -> listOf(
            OnboardingStepSpec(TARGET_REPEAT_WEEKDAYS, TARGET_REPEAT_WEEKDAYS, SingAlarmIcons.RepeatWeekly, R.string.onboarding_short_repeat_weekdays),
            OnboardingStepSpec(TARGET_REPEAT_CALENDAR, TARGET_REPEAT_CALENDAR, SingAlarmIcons.RingCalendar, R.string.onboarding_short_repeat_calendar)
        )
        OnboardingPageKey.LIBRARY -> listOf(
            OnboardingStepSpec(TARGET_LIBRARY_IMPORT, TARGET_LIBRARY_IMPORT, SingAlarmIcons.FileUpload, R.string.onboarding_short_library_import),
            OnboardingStepSpec(TARGET_LIBRARY_FIRST_TRACK, TARGET_LIBRARY_FIRST_TRACK, SingAlarmIcons.MusicNote, R.string.onboarding_short_library_list)
        )
        OnboardingPageKey.RECOGNITION -> listOf(
            OnboardingStepSpec(TARGET_RECOGNITION_DURATION, TARGET_RECOGNITION_DURATION, SingAlarmIcons.Mic, R.string.onboarding_short_recognition_duration),
            OnboardingStepSpec(TARGET_RECOGNITION_PITCH, TARGET_RECOGNITION_PITCH, SingAlarmIcons.MusicNote, R.string.onboarding_short_recognition_pitch)
        )
        OnboardingPageKey.PREVIEW -> listOf(
            OnboardingStepSpec(TARGET_PREVIEW_CARD, TARGET_PREVIEW_CARD, SingAlarmIcons.GpsFixed, R.string.onboarding_short_preview_card)
        )
        OnboardingPageKey.SETTINGS -> listOf(
            OnboardingStepSpec(TARGET_SETTINGS_RECOGNITION, TARGET_SETTINGS_RECOGNITION, SingAlarmIcons.Mic, R.string.onboarding_short_settings_recognition),
            OnboardingStepSpec(TARGET_SETTINGS_LIBRARY, TARGET_SETTINGS_LIBRARY, SingAlarmIcons.LibraryMusic, R.string.onboarding_short_settings_library),
            OnboardingStepSpec(TARGET_SETTINGS_ALARM_VOLUME, TARGET_SETTINGS_ALARM_VOLUME, SingAlarmIcons.VolumeUp, R.string.onboarding_short_settings_volume),
            OnboardingStepSpec(TARGET_SETTINGS_VIBRATION, TARGET_SETTINGS_VIBRATION, SingAlarmIcons.Vibration, R.string.onboarding_short_settings_vibration),
            OnboardingStepSpec(TARGET_SETTINGS_THEME, TARGET_SETTINGS_THEME, SingAlarmIcons.Palette, R.string.onboarding_short_settings_theme),
            OnboardingStepSpec(TARGET_SETTINGS_LANGUAGE, TARGET_SETTINGS_LANGUAGE, SingAlarmIcons.Language, R.string.onboarding_short_settings_language),
            OnboardingStepSpec(TARGET_SETTINGS_SPLASH, TARGET_SETTINGS_SPLASH, SingAlarmIcons.Animation, R.string.onboarding_short_settings_splash),
            OnboardingStepSpec(TARGET_SETTINGS_PREVIEW, TARGET_SETTINGS_PREVIEW, SingAlarmIcons.GpsFixed, R.string.onboarding_short_settings_preview),
            OnboardingStepSpec(TARGET_SETTINGS_PERMISSIONS, TARGET_SETTINGS_PERMISSIONS, SingAlarmIcons.Shield, R.string.onboarding_short_settings_permissions),
            OnboardingStepSpec(TARGET_SETTINGS_DIAGNOSTICS, TARGET_SETTINGS_DIAGNOSTICS, SingAlarmIcons.ErrorOutline, R.string.onboarding_short_settings_diagnostics),
            OnboardingStepSpec(TARGET_SETTINGS_ABOUT, TARGET_SETTINGS_ABOUT, SingAlarmIcons.Info, R.string.onboarding_short_settings_about),
            OnboardingStepSpec(TARGET_SETTINGS_REPLAY, TARGET_SETTINGS_REPLAY, SingAlarmIcons.Refresh, R.string.onboarding_short_settings_replay)
        )
        OnboardingPageKey.LABEL -> listOf(
            OnboardingStepSpec(TARGET_LABEL_ADD, TARGET_LABEL_ADD, SingAlarmIcons.Add, R.string.onboarding_short_label_add),
            OnboardingStepSpec(TARGET_LABEL_LIST, TARGET_LABEL_LIST, SingAlarmIcons.Label, R.string.onboarding_short_label_list)
        )
    }
}

internal interface OnboardingPreferences {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

internal class SharedPrefsOnboardingPreferences(
    private val prefs: SharedPreferences
) : OnboardingPreferences {
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }
}

internal class OnboardingStore(
    private val preferences: OnboardingPreferences
) {
    fun isDisabledAll(): Boolean = preferences.getBoolean(ONBOARDING_DISABLED_ALL_KEY, false)

    fun isAlarmCreated(): Boolean = preferences.getBoolean(ONBOARDING_ALARM_CREATED_KEY, false)

    fun isIntroConfirmed(): Boolean = preferences.getBoolean(ONBOARDING_INTRO_CONFIRMED_KEY, false)

    fun isSeen(pageKey: OnboardingPageKey): Boolean = when (pageKey) {
        OnboardingPageKey.EDITOR -> isAlarmCreated()
        else -> preferences.getBoolean(pageKey.prefKey, false)
    }

    fun shouldAskIntro(pageKey: OnboardingPageKey?, isBlockedByDialog: Boolean): Boolean {
        if (pageKey != OnboardingPageKey.ALARMS || isBlockedByDialog) return false
        return !isDisabledAll() && !isSeen(OnboardingPageKey.ALARMS) && !isIntroConfirmed()
    }

    fun shouldShow(pageKey: OnboardingPageKey?, isBlockedByDialog: Boolean): Boolean {
        if (pageKey == null || isBlockedByDialog) return false
        if (pageKey == OnboardingPageKey.ALARMS && !isIntroConfirmed()) return false
        return !isDisabledAll() && !isSeen(pageKey)
    }

    fun resolveSteps(
        pageKey: OnboardingPageKey,
        availableTargetIds: Set<String>
    ): List<OnboardingStepSpec> =
        OnboardingCatalog.stepsFor(pageKey).filter { it.targetId in availableTargetIds }

    fun markIntroConfirmed() {
        preferences.putBoolean(ONBOARDING_INTRO_CONFIRMED_KEY, true)
    }

    fun markSeen(pageKey: OnboardingPageKey) {
        if (pageKey != OnboardingPageKey.EDITOR) {
            preferences.putBoolean(pageKey.prefKey, true)
        }
    }

    fun markAlarmCreated() {
        preferences.putBoolean(ONBOARDING_ALARM_CREATED_KEY, true)
        preferences.putBoolean(OnboardingPageKey.EDITOR.prefKey, true)
    }

    fun disableAll() {
        preferences.putBoolean(ONBOARDING_DISABLED_ALL_KEY, true)
    }

    fun resetAll() {
        preferences.putBoolean(ONBOARDING_DISABLED_ALL_KEY, false)
        preferences.putBoolean(ONBOARDING_ALARM_CREATED_KEY, false)
        preferences.putBoolean(ONBOARDING_INTRO_CONFIRMED_KEY, false)
        OnboardingPageKey.entries.forEach { key ->
            preferences.putBoolean(key.prefKey, false)
        }
    }
}
