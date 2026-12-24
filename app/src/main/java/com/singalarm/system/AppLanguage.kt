package com.singalarm.system

import android.app.Activity
import android.app.LocaleManager
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import com.singalarm.R
import com.singalarm.data.Prefs
import java.util.Locale

internal enum class AppLanguage(val tag: String, val nativeLabel: String) {
    System("", ""),
    ZhCn("zh-CN", "简体中文"),
    En("en", "English"),
    Ja("ja", "日本語"),
    Ko("ko", "한국어");

    fun label(context: Context): String =
        if (this == System) context.getString(R.string.language_system) else nativeLabel

    companion object {
        const val PREF_KEY = "app_language"

        fun parse(tag: String?): AppLanguage {
            val normalized = tag?.trim().orEmpty()
            if (normalized.isEmpty()) return System
            val lower = normalized.lowercase(Locale.ROOT)
            return when {
                lower.startsWith("zh") -> ZhCn
                lower.startsWith("ja") -> Ja
                lower.startsWith("ko") -> Ko
                lower.startsWith("en") -> En
                else -> En
            }
        }

        fun resolveFallbackTag(systemLanguageTag: String?): AppLanguage {
            val normalized = systemLanguageTag?.trim().orEmpty()
            if (normalized.isEmpty()) return En
            val lower = normalized.lowercase(Locale.ROOT)
            return when {
                lower.startsWith("zh") -> ZhCn
                lower.startsWith("ja") -> Ja
                lower.startsWith("ko") -> Ko
                else -> En
            }
        }

        fun normalizeDisplayLocale(locale: Locale): Locale = when (locale.language.lowercase(Locale.ROOT)) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "ja" -> Locale.JAPANESE
            "ko" -> Locale.KOREAN
            else -> Locale.ENGLISH
        }

        fun current(context: Context): AppLanguage {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
                if (locales == null || locales.isEmpty) return System
                return parse(locales[0]?.toLanguageTag())
            }
            return parse(Prefs.dpSettings(context).getString(PREF_KEY, ""))
        }

        fun apply(context: Context, language: AppLanguage) {
            Prefs.dpSettings(context).edit().putString(PREF_KEY, language.tag).commit()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val manager = context.getSystemService(LocaleManager::class.java)
                manager?.applicationLocales = if (language == System) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
                refreshNotificationChannels(localizedContext(context, language))
            } else {
                val localized = localizedContext(context, language)
                refreshNotificationChannels(localized)
                findActivity(context)?.recreate()
            }
        }

        fun wrapContext(base: Context): Context {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
            val language = parse(Prefs.dpSettings(base).getString(PREF_KEY, ""))
            if (language == System) return base
            return localizedContext(base, language)
        }

        fun effectiveLocale(context: Context): Locale {
            val locales = context.resources.configuration.locales
            val raw = if (!locales.isEmpty) locales[0] else Locale.getDefault()
            return normalizeDisplayLocale(raw)
        }

        private fun findActivity(context: Context): Activity? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is Activity) return current
                current = current.baseContext
            }
            return current as? Activity
        }

        private fun localizedContext(base: Context, language: AppLanguage): Context {
            val config = Configuration(base.resources.configuration)
            if (language == System) {
                val systemLocales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    base.getSystemService(LocaleManager::class.java)?.systemLocales
                        ?.takeIf { !it.isEmpty }
                        ?: Resources.getSystem().configuration.locales
                } else {
                    Resources.getSystem().configuration.locales
                }
                config.setLocales(systemLocales)
                return base.createConfigurationContext(config)
            }
            val locale = Locale.forLanguageTag(language.tag)
            config.setLocale(locale)
            config.setLocales(LocaleList(locale))
            return base.createConfigurationContext(config)
        }

        internal fun refreshNotificationChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching {
                nm.ensureRingChannel(context)
                SnoozeNotification.ensureChannel(context, nm)
            }
        }
    }
}
