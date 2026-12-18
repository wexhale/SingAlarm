# SingAlarm

Android 跟唱闹钟，用户通过跟唱音乐解除闹钟。

## 工作方式

- 主控用 `diy-project-flow` 管理研发，开发负责实现，审查独立验证。咨询和只读审查无需建单。
- 开工先查本地看板（`docs/work/board.md`）和对应工作项（`docs/work/`），续接时核对最近确认和实际版本。
- 按[开发规范](docs/development/开发规范.md)检查工作区和文件锁。唯一集成分支为 `main`。
- 标准研发和高风险修改须独立审查。推送、部署、正式发布和发布标签分别授权。

## 项目导航

- [产品需求](docs/product/产品需求.md) · [设计规范](docs/design/) · [贡献指南](docs/development/贡献指南.md)
- 历史任务（`docs/archived/`）及旧流程仅供追溯。

## 修改前按目录读规则

- [Android 与 Gradle](app/AGENTS.md)
- [音频实验](prototypes/audio/AGENTS.md)
- 交互原型（`prototypes/ui/AGENTS.md`，本地未入库）

## 常用命令

在仓库根目录运行。

| 操作 | 命令 |
|---|---|
| 检查工作区 | `python3 scripts/worktree/pool.py status` |
| 构建与单测 | `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon` |
| 检查项目 | `python3 scripts/maintenance/doctor.py` |
| 刷新看板 | `python3 ~/.agents/skills/diy-project-flow/scripts/flow.py board` |
| 校验看板 | `python3 ~/.agents/skills/diy-project-flow/scripts/flow.py check` |
