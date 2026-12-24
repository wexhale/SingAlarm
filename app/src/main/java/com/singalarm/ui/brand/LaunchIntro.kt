package com.singalarm.ui.brand

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.singalarm.R
import com.singalarm.data.Prefs
import com.singalarm.data.StorageEnvironment
import com.singalarm.data.Store
import com.singalarm.ui.BRAND_LAUNCH_ANIMATION_KEY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.random.Random

internal const val DEFAULT_BRAND_ANIMATION = false
internal fun brandAnimationEnabled(prefs: SharedPreferences) =
    prefs.getBoolean(BRAND_LAUNCH_ANIMATION_KEY, DEFAULT_BRAND_ANIMATION)

internal enum class IntroEntry { CreatePending, Prompt, Migrate, OpenApp }

internal fun pickInitialLaunchStyle(random: Random = Random.Default): LaunchStyle =
    LaunchStyle.entries[random.nextInt(LaunchStyle.entries.size)]

internal fun introEntry(state: String?, existing: Boolean) = when (state) {
    null -> if (existing) IntroEntry.Migrate else IntroEntry.CreatePending
    "pending" -> IntroEntry.Prompt
    else -> IntroEntry.OpenApp
}

internal data class LaunchDecision(val entry: IntroEntry, val enabled: Boolean, val style: LaunchStyle)

internal object LaunchIntro {
    private const val KEY = "launchIntroV1"
    private val mutex = Mutex()
    // commit() can update the process-local preferences even when its disk write fails.
    private var uncommitted: String? = null

    private fun write(prefs: SharedPreferences, value: String, style: LaunchStyle? = null) {
        uncommitted = value
        val editor = prefs.edit().putString(KEY, value)
        if (style != null) editor.putString(LaunchStyle.preference, style.name)
        if (!editor.commit()) throw IOException("启动状态保存失败")
        uncommitted = null
    }

    suspend fun read(context: Context): LaunchDecision = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(StorageEnvironment.isUserUnlockedSafe(context))
            val prefs = Prefs.shared(context)
            val retry = uncommitted
            val state = if (retry == "pending") null else prefs.all[KEY]?.toString()
            val existing = state == null && (prefs.getBoolean("permissionGuideShown", false) ||
                (retry != "pending" && prefs.contains(LaunchStyle.preference)) ||
                prefs.getBoolean("practiceInstalled", false) || prefs.contains(BRAND_LAUNCH_ANIMATION_KEY) ||
                Store.get(context).dao().let { it.alarms().isNotEmpty() || it.tracks().first().isNotEmpty() })
            val decision = LaunchDecision(introEntry(state, existing), brandAnimationEnabled(prefs), LaunchStyle.saved(prefs))
            when (decision.entry) {
                IntroEntry.CreatePending -> {
                    val style = if (retry == "pending") decision.style else pickInitialLaunchStyle()
                    write(prefs, "pending", style)
                    return@withLock decision.copy(style = style)
                }
                IntroEntry.Migrate -> write(prefs, "done")
                else -> retry?.let { write(prefs, it) }
            }
            decision
        }
    }

    suspend fun confirm(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(StorageEnvironment.isUserUnlockedSafe(context))
            write(Prefs.shared(context), "done")
        }
    }
}

@Composable
internal fun IntroPrompt(saving: Boolean, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.intro_title)) },
        text = { Text(stringResource(R.string.intro_body)) },
        confirmButton = { com.singalarm.ui.SmoothTextButton(onClick = confirm, enabled = !saving) { Text(stringResource(R.string.common_got_it)) } })
}
