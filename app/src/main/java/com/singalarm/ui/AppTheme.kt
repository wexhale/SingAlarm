package com.singalarm.ui

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.singalarm.R

internal enum class AppTheme(
    val id: String, @StringRes val labelRes: Int,
    val background: Int, val card: Int, val border: Int, val muted: Int,
    val accent: Int, val pending: Int, val gradientStart: Int, val gradientMiddle: Int, val gradientEnd: Int
) {
    Graphite("graphite_mint", R.string.theme_graphite_mint, 0xff0e1414.toInt(), 0xff1e2424.toInt(), 0xff343c3b.toInt(),
        0xffaebbb8.toInt(), 0xffaff1df.toInt(), 0xffff938a.toInt(), 0xff20312e.toInt(), 0xff1c2726.toInt(), 0xff121a19.toInt()),
    Midnight("midnight_teal", R.string.theme_midnight_teal, 0xff080b0e.toInt(), 0xff11161a.toInt(), 0xff232c32.toInt(),
        0xff9aa8ad.toInt(), 0xff45e0b5.toInt(), 0xfff0b45a.toInt(), 0xff0d2420.toInt(), 0xff101a1d.toInt(), 0xff0b1114.toInt());

    val foreground = 0xfff2f7f5.toInt()
    val scheme by lazy {
        darkColorScheme(primary = Color(accent), onPrimary = Color(background), secondary = Color(accent),
            background = Color(background), onBackground = Color(foreground), surface = Color(card),
            onSurface = Color(foreground), surfaceVariant = Color(card), onSurfaceVariant = Color(muted),
            outline = Color(border), outlineVariant = Color(border), surfaceContainerHigh = Color(card))
    }

    companion object {
        const val KEY = "ui_theme"
        fun parse(value: Any?) = values().firstOrNull { it.id == value } ?: Midnight
        fun read(prefs: SharedPreferences) = parse(prefs.all[KEY])
    }
}

internal val LocalAppTheme = staticCompositionLocalOf { AppTheme.Midnight }
