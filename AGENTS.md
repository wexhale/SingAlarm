# SingAlarm

Android 跟唱闹钟：用户通过跟唱音乐解除闹钟。

## 项目结构

- `app/`：Android 应用（Kotlin、Jetpack Compose）
- `prototypes/audio/`：离线音频实验与 Python 回归测试
- `docs/`：产品、贡献与品牌文档，索引见 [docs/README.md](docs/README.md)

## 开发约定

- 唯一长期集成分支为 `main`；请从最新 `main` 创建短期分支，通过 Pull Request 提交，分支与 DCO 要求见[贡献指南](docs/development/贡献指南.md)。
- 提交须包含符合 DCO 1.1 的 `Signed-off-by`；贡献按 Apache-2.0 授权。
- 修改 `app/` 或 Gradle 前先读 [app/AGENTS.md](app/AGENTS.md)；修改音频实验前先读 [prototypes/audio/README.md](prototypes/audio/README.md)。
- 不要提交密钥、签名文件、个人录音或大体积原始音频。

## 常用命令

在仓库根目录运行：

| 操作 | 命令 |
|---|---|
| 构建与单测 | `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon` |
| 音频离线测试 | `python3 -m unittest discover -s prototypes/audio` |
| 项目检查 | `python3 scripts/maintenance/doctor.py` |
