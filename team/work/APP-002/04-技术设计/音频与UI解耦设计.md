# 音频与 UI 解耦设计（`R06～R08`）与阶段 05 契约矩阵

- **所属阶段**：`04 技术设计`
- **基线提交**：`develop` @ `d5f168a`
- **覆盖需求**（严格对齐 `产品需求.md`）：
  - `R06`：跟唱累计、中断冻结与采集释放
  - `R07`：曲库导入、分析并发与试听隔离
  - `R08`：音频参数口径与降级门禁
  - 工程债清理（`WheelPicker` 去重与 13 个空目录清理）
- **关联决策**：`D-R01`～`D-R04`、[`ADR-001`](ADR-001-录音归属与生命周期.md)

---

## 1. `R08`：音频参数映射、`SingingMatcher` 接线与原型门禁（`D-R02`、`D-R03`）

### 1.1 音量门限映射：`volumePercentToMinDbfs`（`D-R03`）
修正 `RingActivity.kt:115` 原公式 `20 * log10(20 / 100.0) = -13.98 dBFS` 过严问题，提取纯函数 `volumePercentToMinDbfs(percent: Int): Double`：
- **分段线性映射（输入钳位 `0..100`）**：
  - `0%` → `-50.0 dBFS`
  - `20%`（默认）→ **`-38.0 dBFS`**
  - `100%` → `-10.0 dBFS`
- 公式：
  - $p \le 20$：$-50.0 + 0.6 \times p$
  - $p > 20$：$-38.0 + 0.35 \times (p - 20)$

### 1.2 音准容差映射：`pitchPercentToTolerance`（`D-R02`）
- 对齐 `SingingMatcher.kt:59, 62` 现行频率比体系 `[1 - tol, 1 + tol]`：
  - `fun pitchPercentToTolerance(percent: Int): Double = percent.coerceIn(1, 30) / 100.0`
  - 默认 `percent = 10` → `tolerance = 0.10`（有效频率比区间 **`0.90..1.10`**）。
- `SingingMatcher` 新增带默认值参数 `tolerance: Double = 0.10`，状态文案展示与有效时间累计共用同一判定函数，禁止两处各自硬编码 `.9..1.1`。

### 1.3 `sensitivity`/`match` 标注与「原型实现」门禁
- `Settings.kt` 保留 `sensitivity` 与 `match` 滑块及其持久化键名，界面文案明确标注：**`待 T-001 标定（当前预留）`**。
- 端侧跟唱自动解锁能力在 `RingActivity` 与 `Settings` 跟唱说明处明确标注为 **`原型实现（T-001 V4 标定前）`**。

---

## 2. `R06`：`CaptureLoop`、`PlaybackClock` 公共契约与累计冻结

### 2.1 `LOCK-CONTRACT` 音频采集与时钟契约定义
```kotlin
/** 抽象麦克风采集源，隔离 Android AudioRecord 便于 L1 JVM 桩测试 */
interface AudioCaptureSource {
    fun start(): Boolean
    fun read(buffer: ShortArray, offset: Int, size: Int): Int // < 0 表示错误或已停止
    fun stop()
    fun release()
}

/** 无锁播放时钟：仅由播放控制线程写锚点，采集线程只读推算，严禁跨线程调用 MediaPlayer */
interface PlaybackClock {
    fun currentPositionMs(nowMonoNs: Long = System.nanoTime()): Long?
}

data class PlaybackAnchor(
    val anchorPosMs: Long,
    val anchorMonoNs: Long,
    val playing: Boolean,
    val durationMs: Long // <= 0 表示未知或非循环
)
```
- **`PlaybackClock` 语义**：
  - 播放暂停、失焦或未起播（`playing == false`）时返回 `null`（采集循环跳过匹配并保持当前累计冻结）；
  - 循环播放（`durationMs > 0`）时按 `(anchorPosMs + elapsedMs) % durationMs` 取模推算帧首播放位置，避免回绕断层。
- **累计冻结与恢复**：短暂停顿（200ms）、长时停顿（60s）、来电失焦、打开强关弹窗或配置变更期间，`ActiveRingSession.accumulatedMs` 保持冻结；恢复后基于该值继续累加，达标仅触发一次解锁。

---

## 3. `R07`：曲库分析并发治理、取消语义与试听焦点隔离

### 3.1 `MelodicCollector` 与 `AnalysisJobs` 并发闭环
1. **纯 Kotlin `MelodicCollector`**：剥离 `SongAnalyzer.kt:104` 对 `android.media.MediaFormat` 的直接依赖，定义纯 Kotlin 接口：
   ```kotlin
   interface MelodicCollector {
       fun appendPcm16Mono(samples: ShortArray, count: Int, sampleRateHz: Int)
       fun finish(): MelodyTemplate?
   }
   ```
2. **解码循环取消传播 + 任务代次校验**：
   - `AnalysisJobs` 使用 `ConcurrentHashMap<String, Pair<Long, Job>>` 按 `track.uri` 跟踪任务代次（`generation`）与 `Job`；同 URI 发起新分析时取消旧任务并替换代次。
   - **可取消的 `Semaphore(2)`**：协程等待许可时使用标准挂起 `semaphore.acquire()`（支持 `Job.cancel()` 立即唤醒退出，禁止阻塞线程等锁）；所有 `catch` 块先放行 `CancellationException`（`if (e is CancellationException) throw e`）。
   - `SongAnalyzer.analyze(..., isCancelled: () -> Boolean)` 在原生解码循环内每次迭代轮询 `isCancelled()` 并及时中止解码。
   - **写库前双重核对**：写出 `.sat` 文件与更新 Room `"就绪"` 状态前，必须校验当前任务仍匹配最新 `generation` 且曲目仍在库中（未被删除）；若任务被外部取消（非替换）且未完成，恢复曲目状态为 `"未分析"`，严禁误标 `"分析失败"`。

### 3.2 试听隔离（含静音闹钟）
- 确认当前仅 `Library.kt` 与 `RingActivity.preview` 存在试听播放器（`Settings.kt` 与 `Editor.kt` 无试听播放器）。
- 试听时申请 `AUDIOFOCUS_GAIN_TRANSIENT`，离开页面立即释放。
- **静音闹钟打断**：`Library` 与 `RingActivity.preview` 直接订阅 `RingSessionBus.activeSession`；一旦 `activeSession != null`（即便是 `SILENT_RING_URI` 不申请系统音频焦点的静音闹钟），立即停止试听并 `release()` `MediaPlayer`。

---

## 4. `R08` / 工程债清理：UI 去重与目录收敛

1. **`WheelPicker` 参数化提取**：`Editor.kt:32`（`ClockWheel` 行高 `48.dp` / 容器 `240.dp`）与 `TimingWheel`/`IntervalDialog`（行高 `44.dp` / 容器 `220.dp`）合并为参数化 `WheelPicker(rowHeight: Dp, visibleCount: Int, ...)`，保持 `UI-001` 像素级视觉零漂移。
2. **清理 13 个空目录**：仅删除确认无任何文件与资源的空目录，不触动非空目录及 `team/`、`docs/`。
3. **严格排除项**：不重写 `RingLayout.kt` 为 Compose；不引入 `DataStore`、`Media3`、`Hilt` 或任何新第三方 Gradle 依赖；不新增 `SingRecordEntity`、歌曲详情页或校准页。

---

## 5. 共享锁归属与 L1～L4 验证矩阵（对接阶段 05）

### 5.1 5 类共享锁精确文件所有权

| 共享锁标识 | 锁定资产（按真实仓库） | 唯一持有规则（严禁并行写） |
| :--- | :--- | :--- |
| **`LOCK-GRADLE`** | `app/build.gradle.kts`、`settings.gradle.kts` | 仅与 `LOCK-STORE` 的 Room Schema 导出任务由同一任务单串行持有（配置 `ksp { arg("room.schemaLocation", "$projectDir/schemas") }`） |
| **`LOCK-MANIFEST`** | `app/src/main/AndroidManifest.xml`（及联动 `Settings.kt:106-109`） | 仅权限收敛任务单独占持有（移除 `SYSTEM_ALERT_WINDOW` 与对应权限页行） |
| **`LOCK-STORE`** | `app/src/main/java/com/singalarm/data/Store.kt`、`app/schemas/` | 先由 Schema 基线任务单持有（加 `exportSchema = true`），合入 `develop` 后再由 `R03` Repository/事务任务单串行持有 |
| **`LOCK-TEMPLATE`** | `MelodyTemplate.kt`（`.sat` `SAT1` 二进制格式） | 仅做 `LegacyTemplateTest` 回归快照，只读不改格式 |
| **`LOCK-CONTRACT`** | `ActiveRingSession`、`RingSessionBus`、`ScheduleIndexCodec`、`AudioCaptureSource`、`PlaybackClock`、`MelodicCollector` 及 `RingService.kt`/`RingActivity.kt` 公共接缝 | 先行契约任务单落定并合入 `develop` 后，下游任务仅只读消费；`RingService.kt` 与 `RingActivity.kt` 的接缝改造按任务单串行合入，禁止双 Worktree 并发改同一文件 |

### 5.2 L1～L4 验证分层（严格对齐 `app/AGENTS.md`）
- **L1（JVM 构建与单测）**：`./gradlew :app:assembleDebug :app:testDebugUnitTest --offline --no-daemon`。**注意**：离线环境无 `kotlinx-coroutines-test` 与 `Dispatchers.Main`，异步单测注入 `CoroutineDispatcher` 与 `Clock`，统一使用 `runBlocking` / 同步桩。覆盖：现有 12 条 + `LegacyAlarmSnapshotTest`、`LegacyTemplateTest`、`ScheduleIndexCodec`（纯 Kotlin JSON + 坏项跳过）、`OccurrenceCalculator`（DST/跨日/跨时区 `skipAt`）、`volumePercentToMinDbfs`、`pitchPercentToTolerance`、`RingQueue`/`RingSessionBus`、`CaptureLoop`、`AnalysisJobs` 取消传播。
- **L2（模拟器/插桩测试）**：Room `com.singalarm.data.Store` SQLite Schema/Migration 校验、冷启动、基础 UI 路径。
- **L3（真机清单，阶段 08 执行）**：Direct Boot 解锁前后响铃与 `nap` 保留、多闹钟同刻切换 + `openActive()`、通话中延迟焦点暂停超时与恢复、`AudioRecord` 旋转/前后台切换零并发冲突。
- **L4（真机音频盲评）**：按 `audio-prototype/AGENTS.md` 独立里程碑执行。
