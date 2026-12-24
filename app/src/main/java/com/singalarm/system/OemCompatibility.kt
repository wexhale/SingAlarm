package com.singalarm.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import com.singalarm.R

data class DeviceProfile(val manufacturer: String, val brand: String, val model: String,
                         val sdkInt: Int, val release: String)

enum class OemFamily { HONOR, HUAWEI, XIAOMI, OPPO, VIVO, SAMSUNG, STANDARD }

enum class OemSettingAction { ON, OFF, MODE }

data class OemSettingStep(
    @StringRes val labelRes: Int,
    val action: OemSettingAction,
    @StringRes val tagRes: Int = 0
)

data class OemRingChannelGuide(
    @StringRes val pathHintRes: Int?,
    val steps: List<OemSettingStep>
)

class OemBackgroundGuide(
    @StringRes val titleRes: Int,
    @StringRes val guidanceRes: Int,
    @StringRes val manualPathRes: Int,
    val steps: List<OemSettingStep>,
    private val candidates: () -> List<Intent> = { emptyList() },
    val requiresManualConfirmation: Boolean = true
) {
    val candidateIntents get() = candidates()
}

object OemCompatibility {
    fun detectFamily(manufacturer: String, brand: String): OemFamily {
        for (value in listOf(brand, manufacturer)) {
            when (value.trim().lowercase()) {
                "honor" -> return OemFamily.HONOR
                "huawei" -> return OemFamily.HUAWEI
                "xiaomi", "redmi", "poco" -> return OemFamily.XIAOMI
                "oppo", "oneplus", "realme" -> return OemFamily.OPPO
                "vivo", "iqoo" -> return OemFamily.VIVO
                "samsung" -> return OemFamily.SAMSUNG
            }
        }
        return OemFamily.STANDARD
    }

    @StringRes
    fun ringChannelGuidanceRes(family: OemFamily): Int = when (family) {
        OemFamily.HONOR, OemFamily.HUAWEI -> R.string.oem_ring_guidance_honor
        OemFamily.XIAOMI, OemFamily.VIVO -> R.string.oem_ring_guidance_xiaomi
        OemFamily.OPPO -> R.string.oem_ring_guidance_oppo
        OemFamily.SAMSUNG -> R.string.oem_ring_guidance_samsung
        OemFamily.STANDARD -> R.string.oem_ring_guidance_standard
    }

    fun ringChannelGuide(family: OemFamily): OemRingChannelGuide = when (family) {
        OemFamily.HONOR, OemFamily.HUAWEI -> OemRingChannelGuide(
            pathHintRes = R.string.oem_ring_path_honor,
            steps = listOf(
                OemSettingStep(R.string.oem_step_banners, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_lockscreen, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_silent_notif, OemSettingAction.OFF)
            )
        )
        OemFamily.XIAOMI, OemFamily.VIVO -> OemRingChannelGuide(
            pathHintRes = null,
            steps = listOf(
                OemSettingStep(R.string.oem_step_floating, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_lockscreen, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_silent_notif, OemSettingAction.OFF)
            )
        )
        OemFamily.OPPO -> OemRingChannelGuide(
            pathHintRes = null,
            steps = listOf(
                OemSettingStep(R.string.oem_step_banners, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_lockscreen, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_priority, OemSettingAction.MODE, R.string.oem_mode_high)
            )
        )
        OemFamily.SAMSUNG -> OemRingChannelGuide(
            pathHintRes = null,
            steps = listOf(
                OemSettingStep(R.string.oem_step_notif_style, OemSettingAction.MODE, R.string.oem_mode_alert),
                OemSettingStep(R.string.oem_step_popup, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_show_lockscreen, OemSettingAction.ON)
            )
        )
        OemFamily.STANDARD -> OemRingChannelGuide(
            pathHintRes = null,
            steps = listOf(
                OemSettingStep(R.string.oem_step_allow_notif, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_popup_alert, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_show_lockscreen, OemSettingAction.ON),
                OemSettingStep(R.string.oem_step_silent, OemSettingAction.OFF)
            )
        )
    }

    fun backgroundGuide(family: OemFamily, packageName: String): OemBackgroundGuide? {
        fun page(pkg: String, activity: String) = Intent().setClassName(pkg, activity)
        return when (family) {
            OemFamily.HONOR -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_honor,
                manualPathRes = R.string.oem_bg_manual_honor,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_manual_manage, OemSettingAction.MODE, R.string.oem_mode_switch),
                    OemSettingStep(R.string.oem_step_auto_launch, OemSettingAction.ON),
                    OemSettingStep(R.string.oem_step_run_background, OemSettingAction.ON)
                ),
                candidates = { listOf(Intent("hihonor.intent.action.HSM_STARTUPAPP_MANAGER").setPackage("com.hihonor.systemmanager")) }
            )
            OemFamily.HUAWEI -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_honor,
                manualPathRes = R.string.oem_bg_manual_honor,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_manual_manage, OemSettingAction.MODE, R.string.oem_mode_switch),
                    OemSettingStep(R.string.oem_step_auto_launch, OemSettingAction.ON),
                    OemSettingStep(R.string.oem_step_run_background, OemSettingAction.ON)
                ),
                candidates = { listOf(
                    Intent("huawei.intent.action.HSM_BOOTAPP_MANAGER").setPackage("com.huawei.systemmanager"),
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                ) }
            )
            OemFamily.XIAOMI -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_xiaomi,
                manualPathRes = R.string.oem_bg_manual_xiaomi,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_autostart, OemSettingAction.ON),
                    OemSettingStep(R.string.oem_step_battery_saver, OemSettingAction.MODE, R.string.oem_mode_unrestricted),
                    OemSettingStep(R.string.oem_step_lockscreen_popup, OemSettingAction.ON)
                ),
                candidates = { listOf(
                    Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter").putExtra("package_name", packageName),
                    page("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                ) }
            )
            OemFamily.OPPO -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_oppo,
                manualPathRes = R.string.oem_bg_manual_oppo,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_autostart, OemSettingAction.ON),
                    OemSettingStep(R.string.oem_step_full_background, OemSettingAction.ON)
                ),
                candidates = { listOf(
                    page("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                    page("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")
                ) }
            )
            OemFamily.VIVO -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_vivo,
                manualPathRes = R.string.oem_bg_manual_vivo,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_autostart, OemSettingAction.ON),
                    OemSettingStep(R.string.oem_step_high_bg_power, OemSettingAction.ON)
                ),
                candidates = { listOf(
                    page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                    page("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                ) }
            )
            OemFamily.SAMSUNG -> OemBackgroundGuide(
                titleRes = R.string.oem_bg_title,
                guidanceRes = R.string.oem_bg_guidance_samsung,
                manualPathRes = R.string.oem_bg_manual_samsung,
                steps = listOf(
                    OemSettingStep(R.string.oem_step_battery_usage, OemSettingAction.MODE, R.string.oem_mode_unrestricted),
                    OemSettingStep(R.string.oem_step_deep_sleeping, OemSettingAction.OFF)
                )
            )
            OemFamily.STANDARD -> null
        }
    }
}

object OemSettingsNavigator {
    fun tryOpen(context: Context, intents: List<Intent>, launcher: (Intent) -> Unit): Boolean {
        for (intent in intents) {
            try {
                if (context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) == null) continue
                launcher(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        return false
    }
}
