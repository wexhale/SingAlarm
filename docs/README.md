# SingAlarm 项目文档

| 需要做什么 | 入口 |
|---|---|
| 了解产品 | [产品总览](product/产品总览.md) · [产品需求文档（PRD）](product/产品需求文档-PRD.md) · [历史文档](product/产品需求.md) |
| 查阅设计 | [品牌规范](design/品牌规范.md) · [设计系统](design/DESIGN-SYSTEM.md) · 交互原型（本地 `prototypes/ui/`） |
| 参与开发 | [贡献指南](development/贡献指南.md) · [技术设计](architecture/) · [研发计划](development/) |
| 查看任务 | 项目看板（本地 `docs/work/board.md`）· 历史任务（本地 `docs/archived/`） |
| 协作与验收 | [现行流程及命令](../AGENTS.md) · [Android 验证](../app/AGENTS.md) |
| 制作宣传视频 | 策划与工程（本地 `docs/marketing/promo-video/` 与 `tools/promo-video/`） |

## 在仓库根目录运行

运行 `python3 scripts/worktree/pool.py cleanup` 批量预览。仅用 `cleanup --verified feat/任务编号 fix/任务编号` 指定测试和验收已通过的任务。每个槽位独立检查合并状态及本地文件，跳过非池工作区。超时只提示复核。

- 用 `python3 scripts/maintenance/doctor.py` 检查本地链接、工作区和受版本管理的文件。用 `git worktree prune --dry-run --verbose` 预览过期登记，核实设备挂载及提交归档后再执行 `git worktree prune --verbose`。活跃工作区按[共享池规则](../AGENTS.md)释放。
- 安装 NumPy 后执行 `python3 -m unittest discover -s prototypes/audio` 和 `python3 scripts/audio/check_cli.py`。
- 使用 JDK 17、Android SDK 35 和 Build Tools 36.0.0，配置 ANDROID_HOME 后执行 `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon`。
- 宣传工程在本地 `tools/promo-video` 内运行 `npm ci`；按本地 `docs/marketing/promo-video/design-spec.md` 与 `FREESOUND-CREDITS.md` 补齐未入库的已获许可背景音乐和 CC0 音效后执行 `npm run render`。
