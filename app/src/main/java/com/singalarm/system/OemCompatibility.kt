package com.singalarm.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class DeviceProfile(val manufacturer: String, val brand: String, val model: String,
                         val sdkInt: Int, val release: String)

enum class OemFamily { HONOR, HUAWEI, XIAOMI, OPPO, VIVO, SAMSUNG, STANDARD }

class OemBackgroundGuide(val title: String, val guidance: String, val manualPath: String,
                         private val candidates: () -> List<Intent> = { emptyList() },
                         val requiresManualConfirmation: Boolean = true) {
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
        OemFamily.HONOR -> "荣耀手机要让响铃页覆盖锁屏，必须开启「横幅通知」。点此进入「提醒方式」，同时开启「锁屏通知」，并关闭「静默通知」。"
        OemFamily.HUAWEI -> "在「闹钟响铃」提醒方式中开启横幅和锁屏通知。"
        OemFamily.XIAOMI -> "允许「闹钟响铃」发送悬浮通知和锁屏通知。"
        OemFamily.OPPO -> "开启「闹钟响铃」通知，允许横幅提醒和锁屏显示。"
        OemFamily.VIVO -> "进入「闹钟响铃」，允许悬浮提醒和锁屏通知。"
        OemFamily.SAMSUNG -> "在「闹钟响铃」通知类别中选择提醒，允许弹出显示。"
        OemFamily.STANDARD -> "开启「闹钟响铃」通知，允许弹出提醒和锁屏显示。"
    }

    fun backgroundGuide(family: OemFamily, packageName: String): OemBackgroundGuide? {
        fun page(pkg: String, activity: String) = Intent().setClassName(pkg, activity)
        return when (family) {
            OemFamily.HONOR -> OemBackgroundGuide("应用启动管理（荣耀）", "找到「跟唱闹钟」，改为手动管理，开启「允许自启动」和「允许后台活动」。在最近任务中锁定闹钟卡片，避免一键清理中断响铃。",
                "请在手机设置中搜索「应用启动管理」。", { listOf(Intent("hihonor.intent.action.HSM_STARTUPAPP_MANAGER").setPackage("com.hihonor.systemmanager")) })
            OemFamily.HUAWEI -> OemBackgroundGuide("应用启动管理（华为）", "手动允许自启动和后台活动。HarmonyOS 兼容环境请按系统实际菜单操作。",
                "在设置中搜索「应用启动管理」。", { listOf(Intent("huawei.intent.action.HSM_BOOTAPP_MANAGER").setPackage("com.huawei.systemmanager"),
                    page("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")) })
            OemFamily.XIAOMI -> OemBackgroundGuide("后台管理（小米）", "开启自启动，省电策略设为「无限制」，允许锁屏显示和后台弹出界面。",
                "在手机管家中打开「应用管理」，查找「跟唱闹钟」。", { listOf(Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter").putExtra("package_name", packageName),
                    page("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")) })
            OemFamily.OPPO -> OemBackgroundGuide("后台管理（OPPO）", "开启自启动，并在应用耗电管理中允许完全后台行为。",
                "在设置中搜索「自启动管理」或「应用耗电管理」。", { listOf(
                    page("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                    page("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity")) })
            OemFamily.VIVO -> OemBackgroundGuide("后台管理（vivo）", "允许自启动与后台高耗电运行。",
                "在 i 管家中查找「自启动管理」，在电池设置中查找「后台耗电管理」。", { listOf(
                    page("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                    page("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")) })
            OemFamily.SAMSUNG -> OemBackgroundGuide("后台管理（三星）", "在应用电池设置中选择「不受限制」，并将跟唱闹钟移出「深度休眠应用」。",
                "打开应用详情中的「电池」，再到系统电池设置查看「后台使用限制」。")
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
