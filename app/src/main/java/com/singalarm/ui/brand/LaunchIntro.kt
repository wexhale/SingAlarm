package com.singalarm.ui.brand

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.singalarm.R
import com.singalarm.data.Prefs
import com.singalarm.data.StorageEnvironment
import com.singalarm.data.Store
import com.singalarm.ui.BRAND_LAUNCH_ANIMATION_KEY
import com.singalarm.ui.LocalAppTheme
import com.singalarm.ui.SingAlarmIconSize
import com.singalarm.ui.SingAlarmIcons
import com.singalarm.ui.WindUpCheckIcon
import com.singalarm.ui.rememberSmoothIndication
import com.singalarm.ui.rememberWindUpConfirm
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
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(22.dp)
    val accent = Color(theme.accent)
    val (spinTrigger, triggerConfirm) = rememberWindUpConfirm { confirm() }
    val confirmCd = stringResource(R.string.common_got_it)
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(theme.card))
                .border(1.dp, Color(theme.border), shape)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.36f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        SingAlarmIcons.Animation,
                        contentDescription = null,
                        modifier = Modifier.size(SingAlarmIconSize.Medium),
                        tint = accent
                    )
                }
                Text(
                    stringResource(R.string.intro_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(theme.foreground),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        SingAlarmIcons.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = Color(theme.muted)
                    )
                    Text(
                        stringResource(R.string.intro_body),
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = Color(theme.muted),
                        textAlign = TextAlign.Center
                    )
                }
            }
            HorizontalDivider(color = Color(theme.border))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clickable(
                        enabled = !saving,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = rememberSmoothIndication(accent = true),
                        role = Role.Button,
                        onClick = triggerConfirm
                    )
                    .semantics { contentDescription = confirmCd },
                contentAlignment = Alignment.Center
            ) {
                WindUpCheckIcon(
                    contentDescription = null,
                    size = 30.dp,
                    spinTrigger = spinTrigger,
                    alpha = if (saving) 0.4f else 1f
                )
            }
        }
    }
}
