# Android 应用与系统集成

修改 `app/` 或 Gradle 前先阅读[贡献指南](../docs/development/贡献指南.md)与根 [AGENTS.md](../AGENTS.md)。

## 工程与业务核对要点

- 按现有 Kotlin/Compose 用户路径、Room 持久化和系统行为核对改动；界面行为以[产品需求文档](../docs/product/产品需求文档-PRD.md)为准。
- 调整存储时检查已有闹钟能否读取、编辑和再次调度；后续迁移需开启 Room Schema 导出并留存历史 Schema。
- 接入音频时使用已确认的契约与样例，核对采样时间和播放位置；相关实现与端侧校验参考 [prototypes/audio/README.md](../prototypes/audio/README.md)。
- 涉及闹钟时，从设置、调度、到点响铃走到跟唱解锁或人工停止，核对重复调度、服务收尾和麦克风释放。

## Android 闹钟与后台运行验证要点

凡涉及调度、通知、前台服务或权限的改动，须核对以下系统边界（对应真机矩阵）：
1. **精确闹钟与重启恢复**：Android 12+ `SCHEDULE_EXACT_ALARM` 授权与撤回恢复（如评估 `USE_EXACT_ALARM` 须经 ADR 确认）；`BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED`（Direct Boot）及 `TIME_SET` / `TIMEZONE_CHANGED` 重算调度。
2. **锁屏全屏响铃与通知**：`CATEGORY_ALARM` 高重要性通知、`USE_FULL_SCREEN_INTENT`（Android 14+ `canUseFullScreenIntent` 检查）及 `POST_NOTIFICATIONS` / 通知渠道关闭降级入口。
3. **前台服务与麦克风限制**：`mediaPlayback` 前台服务生命周期、Android 14+ 麦克风使用期间权限约束、多闹钟同刻排队、电话/音频焦点打断及退出后麦克风资源释放。

## 验证层级

严禁将模拟器通过冒充为真机通过；交付说明须标明验证层级：
- **L1（JVM 单元测试）**：每次改动运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon`。
- **L2（模拟器/插桩测试）**：验证冷启动、UI 交互路径、Room 持久化与基础调度。
- **L3（真机清单）**：在目标真机上覆盖锁屏、后台、强杀、权限撤回、重启，并附 `adb logcat` 与 `adb shell dumpsys alarm` 证据；未实测项必须单列为「待真机验证」。
- **L4（真机音频回归）**：音频识别精度与抗干扰回归参考 [prototypes/audio/README.md](../prototypes/audio/README.md)。
