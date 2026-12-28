package com.singalarm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.os.Bundle
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.res.stringResource
import com.singalarm.system.AppLanguage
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
import com.singalarm.ui.ThemeSweepHost
import com.singalarm.ui.brand.IntroEntry
import com.singalarm.ui.brand.IntroPrompt
import com.singalarm.ui.brand.LaunchIntro
import com.singalarm.data.StorageEnvironment
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.singalarm.ui.SmoothGlowIndication
import com.singalarm.ui.SmoothMotion
import com.singalarm.ui.SmoothTextButton
import com.singalarm.data.Prefs
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.singalarm.system.AlarmScheduler
import com.singalarm.system.DiagnosticLevel
import com.singalarm.system.DiagnosticLog

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrapContext(newBase))
    }
    private companion object {
        var firstMainEntry = true
    }

    private var showBrand by mutableStateOf(false)
    private enum class Page { Waiting, Retry, Prompt, App }
    private var page by mutableStateOf(Page.Waiting)
    private var style by mutableStateOf(LaunchStyle.Ring)
    private var splashGone by mutableStateOf(false)
    private var resumed by mutableStateOf(false)
    private var mayAnimate = false
    private var coldMain = false
    private var busy by mutableStateOf(false)

    private fun readEntry() {
        if (busy || !StorageEnvironment.isUserUnlockedSafe(this)) return
        busy = true
        lifecycleScope.launch {
            try {
                val decision = LaunchIntro.read(applicationContext)
                style = decision.style
                val first = decision.entry == IntroEntry.CreatePending
                page = if (first || decision.entry == IntroEntry.Prompt) Page.Prompt else Page.App
                showBrand = mayAnimate && ValueAnimator.areAnimatorsEnabled() &&
                    (first || (page == Page.App && coldMain && decision.enabled))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                page = Page.Retry
            } finally {
                busy = false
            }
        }
    }

    private fun confirmIntro() {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                LaunchIntro.confirm(applicationContext)
                page = Page.App
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.widget.Toast.makeText(this@MainActivity, getString(R.string.main_save_failed_retry), android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }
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
        mayAnimate = false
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
        resumed = true
        if (page == Page.Waiting) readEntry()
        visitingSystemSettings = false
        lifecycleScope.launch { AlarmScheduler.reconcile(this@MainActivity) }
    }
    override fun onPause() {
        resumed = false
        super.onPause()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticLog.installCrashHandler(applicationContext)
        AppLanguage.refreshNotificationChannels(this)
        themePrefs.registerOnSharedPreferenceChangeListener(themeListener)
        refreshTheme()
        val desktop = isTaskRoot && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        mayAnimate = desktop && savedInstanceState == null
        coldMain = mayAnimate && firstMainEntry
        if (!desktop) page = Page.App
        firstMainEntry = false
        if (mayAnimate) splashScreen.setOnExitAnimationListener {
            it.remove()
            splashGone = true
        }
        if (savedInstanceState == null) {
            foregroundEntry++
            DiagnosticLog.record(
                this, DiagnosticLevel.INFO, "app", "main_on_create",
                mapOf("desktop" to desktop, "cold" to coldMain)
            )
        }
        setContent {
            val palette = themeChoice.scheme
            val smoothIndication = remember(themeChoice) {
                SmoothGlowIndication(
                    glowColor = Color(themeChoice.foreground),
                    maxAlpha = SmoothMotion.GLOW_ALPHA_NEUTRAL
                )
            }
            @OptIn(ExperimentalMaterial3Api::class)
            MaterialTheme(colorScheme=palette) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalAppTheme provides themeChoice,
                    LocalContentColor provides palette.onBackground,
                    LocalIndication provides smoothIndication,
                    LocalRippleConfiguration provides null
                ) {
                    ThemeSweepHost(
                        currentTheme = themeChoice,
                        onCommitTheme = { target ->
                            themePrefs.edit().putString(AppTheme.KEY, target.id).apply()
                            refreshTheme()
                        }
                    ) {
                        Surface(modifier = Modifier.fillMaxSize(), color = palette.background) {
                            if (!showBrand || (splashGone && resumed)) {
                                BrandLaunch(showBrand, splashGone, style, { showBrand = false }) {
                                    when (page) {
                                        Page.Waiting -> Unit
                                        Page.Retry -> AlertDialog(onDismissRequest = {},
                                            text = { Text(stringResource(R.string.main_read_launch_failed)) },
                                            confirmButton = { SmoothTextButton(onClick = ::readEntry, enabled = !busy) { Text(stringResource(R.string.common_retry)) } })
                                        Page.Prompt -> if (!showBrand) IntroPrompt(busy, ::confirmIntro) else Unit
                                        Page.App -> AlarmApp(foregroundEntry)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
