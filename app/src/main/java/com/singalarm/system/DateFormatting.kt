package com.singalarm.system

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object DateFormatting {
    fun monthDayWeekdayPattern(locale: Locale): String = when (locale.language.lowercase(Locale.ROOT)) {
        "zh" -> "M月d日 EEEE"
        "ja" -> "M月d日(EEEE)"
        "ko" -> "M월 d일 EEEE"
        else -> "EEE, MMM d"
    }

    fun fullDateWeekdayPattern(locale: Locale): String = when (locale.language.lowercase(Locale.ROOT)) {
        "zh" -> "yyyy年M月d日EEEE"
        "ja" -> "yyyy年M月d日(EEEE)"
        "ko" -> "yyyy년 M월 d일 EEEE"
        else -> "EEEE, MMM d, yyyy"
    }

    fun yearMonthPattern(locale: Locale): String = when (locale.language.lowercase(Locale.ROOT)) {
        "zh", "ja" -> "yyyy年M月"
        "ko" -> "yyyy년 M월"
        else -> "MMM yyyy"
    }

    fun formatMonthDayWeekday(date: LocalDate, locale: Locale): String =
        date.format(DateTimeFormatter.ofPattern(monthDayWeekdayPattern(locale), locale))

    fun formatMonthDayWeekday(dateTime: LocalDateTime, locale: Locale): String =
        dateTime.format(DateTimeFormatter.ofPattern(monthDayWeekdayPattern(locale), locale))

    fun formatMonthDayWeekday(context: Context, date: LocalDate = LocalDate.now()): String =
        formatMonthDayWeekday(date, AppLanguage.effectiveLocale(context))

    fun formatMonthDayWeekday(context: Context, dateTime: LocalDateTime): String =
        formatMonthDayWeekday(dateTime, AppLanguage.effectiveLocale(context))

    fun formatFullDateWeekday(date: LocalDate, locale: Locale): String =
        date.format(DateTimeFormatter.ofPattern(fullDateWeekdayPattern(locale), locale))

    fun formatFullDateWeekday(context: Context, date: LocalDate): String =
        formatFullDateWeekday(date, AppLanguage.effectiveLocale(context))

    fun formatYearMonth(yearMonth: YearMonth, locale: Locale): String =
        yearMonth.format(DateTimeFormatter.ofPattern(yearMonthPattern(locale), locale))
}
