# SingAlarm 项目看板

| 工作项 | 阶段与状态 | 集成版本 | 下一步 |
|---|---|---|---|
| [BUG-006 外放误计](work/BUG-006/任务台账.md) | 08 测试与修复 · TESTING | develop · b75c63f | 真机覆盖安装、同条件复测与负责人确认 |

> 状态机：`BACKLOG` | `READY` | `IN_PROGRESS` | `BLOCKED` | `REVIEW` | `TESTING` | `DONE` | `REJECTED`（定义见 [AI 协作流程](../AI协作流程.md)）。

| 工作项 | 优先级 | 场景 | 阶段与状态 | 主控 / 执行主笔 | 依赖 | 分支 / Worktree | 阻塞项 | 下一步 |
|---|---|---|---|---|---|---|---|---|
| [T-001 音频预研](work/T-001/brief.md) | P0 | A01 | 07 审查与集成（离线已验）· `BLOCKED` | 主控 Antigravity / 算法岗 + 人类真机 | 5 首合法音源、荣耀 Magic4 Pro 真机 | — | 正式真机采样 0/30，缺设备与歌曲 | 落实首测设备与 5 首歌曲，按 `audio-prototype/AGENTS.md` 推进 V0～V4 采样 |
| [UI-001 原型改稿](work/UI-001/brief.md) | P1 | UI01～03 | 03 交互与视觉设计 · `DONE` | 主控 Antigravity / OpenDesign | — | — | 无 | 第 20 版已通过，作为技术与视觉对照基线 |
| [APP-001 安卓应用](work/APP-001/brief.md) | P0 | UI01～03、A01 | 06 已交付调试版 0.1.0 · `REVIEW` | 主控 Antigravity / Codex CLI | 06 阶段确认、`ADR-001` 裁决 | `develop`（`BUG-001` 已合入，构建与 12/12 单测全绿） | 录音归属设计冲突（`ADR-001`）待裁决；真机未验 | 负责人确认 06 交付与 `ADR-001` 后进入 07 独立审查（详见[任务台账](work/APP-001/任务台账.md)） |
| [APP-002 架构重构](work/APP-002/brief.md) | P1 | R01～R08 | 08 测试与修复 · `TESTING` | 主控 Antigravity / Codex CLI | `develop`（K01～K08 已合入，47 项单测通过） | 空闲 | 无 | 真机调度与音频验收待执行，阶段结论待负责人确认（详见[任务台账](work/APP-002/任务台账.md)） |
