# Android 应用与系统集成

## 写权与并发约束

- **`app/` 与 Gradle 的唯一写入者为 Codex CLI**，所有修改必须在独立 Git Worktree 中按任务单 Allowlist 执行；调度、锁与冲突规则见[执行协议](../team/执行协议.md)。
- 触及 5 类共享核心文件（Gradle 构建文件、`AndroidManifest.xml`、`Store.kt`、`MelodyTemplate.kt`、音频契约）前须在任务台账取得独占锁。

## 工程与业务核对要点

- 按任务卡区分 Kotlin/Compose 用户路径、Room 持久化和系统行为。修改界面前对照卡中的原型页面与验收状态；调整存储时检查已有闹钟能否读取、编辑和再次调度（后续迁移需开启 Room Schema 导出并留存历史 Schema）。
- 接入音频时使用当前工作项确认的契约与样例，核对采样时间和播放位置。
- 涉及闹钟时，从设置、调度、到点响铃走到跟唱解锁或人工停止，核对重复调度、服务收尾和麦克风释放。

## Android 闹钟与后台运行验证流程

凡涉及调度、通知、前台服务或权限的任务，须在设计/审查/测试中核对以下系统边界（对应真机矩阵）：
1. **精确闹钟与重启恢复**：Android 12+ `SCHEDULE_EXACT_ALARM` 授权与撤回恢复（如评估 `USE_EXACT_ALARM` 须经 ADR 确认）；`BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED`（Direct Boot）及 `TIME_SET` / `TIMEZONE_CHANGED` 重算调度。
2. **锁屏全屏响铃与通知**：`CATEGORY_ALARM` 高重要性通知、`USE_FULL_SCREEN_INTENT`（Android 14+ `canUseFullScreenIntent` 检查）及 `POST_NOTIFICATIONS` / 通知渠道关闭降级入口。
3. **前台服务与麦克风限制**：`mediaPlayback` 前台服务生命周期、Android 14+ 麦克风使用期间权限约束、多闹钟同刻排队、电话/音频焦点打断及退出后麦克风资源释放。

## 分层验证体系（L1～L4）

严禁将模拟器通过冒充为真机通过，所有交付必须标明验证层级：
- **L1（JVM 单元测试，Codex 每次必跑）**：`./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon`。
- **L2（模拟器/插桩测试，主控每次合入 `develop` 后运行）**：验证冷启动、UI 交互路径、Room 持久化与基础调度。
- **L3（真机脚本化清单，人类真机实验员按里程碑执行）**：在目标真机（如荣耀 Magic4 Pro / Android 15 及 API 31 兼容设备）覆盖锁屏、后台、强杀、权限撤回、重启，并附 `adb logcat` 与 `adb shell dumpsys alarm` 证据；未实测项必须单列为「待真机验证」。
- **L4（真机音频盲评）**：按 [audio-prototype 规则](../audio-prototype/AGENTS.md) 执行 V4 正式试次。
