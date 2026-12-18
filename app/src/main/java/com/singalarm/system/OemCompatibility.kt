package com.singalarm.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class DeviceProfile(val manufacturer: String, val brand: String, val model: String,
                         val sdkInt: Int, val release: String)

enum class OemFamily { HONOR, HUAWEI, XIAOMI, OPPO, VIVO, SAMSUNG, STANDARD }

enum class OemSettingAction { ON, OFF, MODE }

data class OemSettingStep(
    val label: String,
    val action: OemSettingAction,
    val tag: String = ""
)

data class OemRingChannelGuide(
    val pathHint: String?,
    val steps: List<OemSettingStep>
)

class OemBackgroundGuide(
    val title: String,
    val guidance: String,
    val manualPath: String,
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

    fun ringChannelGuidance(family: OemFamily) = when (family) {
        OemFamily.HONOR, OemFamily.HUAWEI -> "点此进入「提醒方式」，开启「横幅通知」和「锁屏通知」，并关闭「静默通知」，确保响铃页覆盖锁屏。"
        OemFamily.XIAOMI, OemFamily.VIVO -> "点此开启「悬浮通知」和「锁屏通知」，并关闭静默，确保到点弹出响铃页。"
        OemFamily.OPPO -> "点此开启「横幅通知」和「锁屏通知」，保持高优先级提醒，确保到点弹出响铃页。"
        OemFamily.SAMSUNG -> "点此选择「提醒」通知样式并允许弹出显示和锁屏显示。"
        OemFamily.STANDARD -> "点此开启允许通知、弹出提醒与锁屏显示，勿设为静默。"
    }

    fun ringChannelGuide(family: OemFamily): OemRingChannelGuide = when (family) {
        OemFamily.HONOR, OemFamily.HUAWEI -> OemRingChannelGuide(
            pathHint = "提醒方式",
            steps = listOf(
                OemSettingStep("横幅通知", OemSettingAction.ON),
                OemSettingStep("锁屏通知", OemSettingAction.ON),
                OemSettingStep("静默通知", OemSettingAction.OFF)
            )
        )
        OemFamily.XIAOMI, OemFamily.VIVO -> OemRingChannelGuide(
            pathHint = null,
            steps = listOf(
                OemSettingStep("悬浮通知", OemSettingAction.ON),
                OemSettingStep("锁屏通知", OemSettingAction.ON),
                OemSettingStep("静默通知", OemSettingAction.OFF)
            )
        )
        OemFamily.OPPO -> OemRingChannelGuide(
            pathHint = null,
            steps = listOf(
                OemSettingStep("横幅通知", OemSettingAction.ON),
                OemSettingStep("锁屏通知", OemSettingAction.ON),
                OemSettingStep("提醒优先级", OemSettingAction.MODE, "高")
            )
        )
        OemFamily.SAMSUNG -> OemRingChannelGuide(
            pathHint = null,
            steps = listOf(
                OemSettingStep("通知样式", OemSettingAction.MODE, "提醒"),
                OemSettingStep("弹出显示", OemSettingAction.ON),
                OemSettingStep("锁屏显示", OemSettingAction.ON)
            )
        )
        OemFamily.STANDARD -> OemRingChannelGuide(
            pathHint = null,
            steps = listOf(
                OemSettingStep("允许通知", OemSettingAction.ON),
                OemSettingStep("弹出提醒", OemSettingAction.ON),
                OemSettingStep("锁屏显示", OemSettingAction.ON),
                OemSettingStep("静默", OemSettingAction.OFF)
            )
        )
    }

    fun backgroundGuide(family: OemFamily, packageName: String): OemBackgroundGuide? {
        fun page(pkg: String, activity: String) = Intent().setClassName(pkg, activity)
        return when (family) {
            OemFamily.HONOR -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "找到「跟唱闹钟」改为手动管理，开启「允许自启动」和「允许后台活动」，避免后台清理中断响铃。",
                manualPath = "请在系统设置中搜索「应用启动管理」。",
                steps = listOf(
                    OemSettingStep("手动管理", OemSettingAction.MODE, "切换"),
                    OemSettingStep("允许自启动", OemSettingAction.ON),
                    OemSettingStep("允许后台活动", OemSettingAction.ON)
                ),
                candidates = { listOf(Intent("hihonor.intent.action.HSM_STARTUPAPP_MANAGER").setPackage("com.hihonor.systemmanager")) }
            )
            OemFamily.HUAWEI -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "找到「跟唱闹钟」改为手动管理，开启「允许自启动」和「允许后台活动」，避免后台清理中断响铃。",
                manualPath = "请在系统设置中搜索「应用启动管理」。",
                steps = listOf(
                    OemSettingStep("手动管理", OemSettingAction.MODE, "切换"),
                    OemSettingStep("允许自启动", OemSettingAction.ON),
                    OemSettingStep("允许后台活动", OemSettingAction.ON)
                ),
                candidates = { listOf(
                    Intent("huawei.intent.action.HSM_BOOTAPP_MANAGER").setPackage("com.huawei.systemmanager"),
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                ) }
            )
            OemFamily.XIAOMI -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "开启「自启动」，省电策略设为「无限制」，并允许锁屏显示和后台弹出界面。",
                manualPath = "请在系统安全或应用管理中找到「跟唱闹钟」并调整后台权限。",
                steps = listOf(
                    OemSettingStep("自启动", OemSettingAction.ON),
                    OemSettingStep("省电策略", OemSettingAction.MODE, "无限制"),
                    OemSettingStep("锁屏显示与后台弹出", OemSettingAction.ON)
                ),
                candidates = { listOf(
                    Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter").putExtra("package_name", packageName),
                    page("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                ) }
            )
            OemFamily.OPPO -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "开启「自启动」，并在应用耗电管理中设为「允许完全后台行为」。",
                manualPath = "请在系统设置中搜索「自启动管理」或「应用耗电管理」。",
                steps = listOf(
                    OemSettingStep("自启动", OemSettingAction.ON),
                    OemSettingStep("允许完全后台行为", OemSettingAction.ON)
                ),
                candidates = { listOf(
                    page("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                    page("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")
                ) }
            )
            OemFamily.VIVO -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "开启「自启动」，并在耗电管理中允许后台高耗电运行。",
                manualPath = "请在系统管家中查找「自启动管理」，并在电池设置中查找「后台耗电管理」。",
                steps = listOf(
                    OemSettingStep("自启动", OemSettingAction.ON),
                    OemSettingStep("允许后台高耗电", OemSettingAction.ON)
                ),
                candidates = { listOf(
                    page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                    page("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                ) }
            )
            OemFamily.SAMSUNG -> OemBackgroundGuide(
                title = "后台自启动",
                guidance = "在应用「电池」设置中设为「不受限制」，并确认未加入「深度休眠应用」。",
                manualPath = "请打开应用详情中的「电池」，并在系统电池设置中查看「后台使用限制」。",
                steps = listOf(
                    OemSettingStep("电池使用", OemSettingAction.MODE, "不受限制"),
                    OemSettingStep("深度休眠应用", OemSettingAction.OFF)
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
