package com.singalarm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.os.Bundle
import android.animation.ValueAnimator
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import com.singalarm.ui.brand.BrandLaunch
import com.singalarm.ui.brand.LaunchStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.*
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.view.WindowInsetsController
import com.singalarm.ui.AppTheme
import com.singalarm.ui.LocalAppTheme
import com.singalarm.ui.AlarmApp
import com.singalarm.ui.BRAND_LAUNCH_ANIMATION_KEY
import com.singalarm.data.Prefs
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.singalarm.system.AlarmScheduler

class MainActivity : ComponentActivity() {
    private companion object {
        var firstMainEntry = true
    }

    private var showBrand by mutableStateOf(false)
    private var themeChoice by mutableStateOf(AppTheme.Midnight)
    private val themePrefs by lazy { Prefs.dpSettings(this) }
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AppTheme.KEY || key == null) refreshTheme()
    }

    private fun refreshTheme() {
        themeChoice = AppTheme.read(themePrefs)
        window.setBackgroundDrawable(ColorDrawable(themeChoice.background))
        window.statusBarColor = themeChoice.background
        window.navigationBarColor = themeChoice.background
        window.decorView.windowInsetsController?.setSystemBarsAppearance(0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }

    override fun onDestroy() {
        themePrefs.unregisterOnSharedPreferenceChangeListener(themeListener)
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        showBrand = false
    }

    private var foregroundEntry by androidx.compose.runtime.mutableIntStateOf(0)
    private var visitingSystemSettings = false

    fun openPermissionSettings(intent: android.content.Intent) {
        visitingSystemSettings = true
        try {
            startActivity(intent)
        } catch (failure: RuntimeException) {
            visitingSystemSettings = false
            throw failure
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (!visitingSystemSettings) foregroundEntry++
    }
    override fun onResume() {
        super.onResume()
        visitingSystemSettings = false
        lifecycleScope.launch { AlarmScheduler.reconcile(this@MainActivity) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themePrefs.registerOnSharedPreferenceChangeListener(themeListener)
        refreshTheme()
        showBrand = firstMainEntry && savedInstanceState == null && isTaskRoot &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            ValueAnimator.areAnimatorsEnabled() && Prefs.shared(this).getBoolean(BRAND_LAUNCH_ANIMATION_KEY, true)
        firstMainEntry = false
        var splashGone by mutableStateOf(false)
        if (showBrand) splashScreen.setOnExitAnimationListener {
            it.remove()
            splashGone = true
        }
        if (savedInstanceState == null) foregroundEntry++
        setContent {
            val palette = themeChoice.scheme
            MaterialTheme(colorScheme=palette) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAppTheme provides themeChoice, LocalContentColor provides palette.onBackground) {
                    val style = androidx.compose.runtime.remember { LaunchStyle.saved(Prefs.shared(this)) }
                    BrandLaunch(showBrand, splashGone, style, { showBrand = false }) { AlarmApp(foregroundEntry) }
                }
            }
        }
    }
}
