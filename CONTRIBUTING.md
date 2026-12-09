# 参与贡献 / Contributing to SingAlarm

感谢您对 **SingAlarm** 的关注！我们欢迎出于**非商业目的**的 Bug 修复、机型适配反馈、音频算法研究讨论、文档完善及代码改进。

Thank you for your interest in **SingAlarm**! We welcome **non-commercial** bug fixes, device compatibility feedback, audio algorithm discussions, documentation improvements, and code contributions.

在提交任何 Issue、Pull Request 或补丁前，请先阅读仓库根目录的 [LICENSE](LICENSE)、[BRAND.md](BRAND.md) 与 [NOTICE](NOTICE)。

---

## 1. 欢迎的贡献类型 / Welcome Contributions

- **问题反馈与真机适配**：报告不同 Android 机型下的锁屏响铃、权限降级、后台存活或外放跟唱识别问题；
- **Bug 修复与稳定性改进**：针对现有功能的非商业代码修复与单元测试补充；
- **音频算法与离线实验**：围绕 `audio-prototype/` 的音高匹配、抗外放干扰等离线实验改进；
- **文档与说明**：修正文档错误、补充使用说明或翻译。

> 在进行较大范围的功能改动前，建议先提交 Issue 与维护者确认方向，避免与当前开发重点冲突。

---

## 2. 版权归属与授权约定 / Copyright & Contribution Licensing

本项目的版权与贡献授权遵循以下明确原则：

1. **原创性与合法授权保证 / Ownership & Non-Infringement Warranty**
   - 您必须拥有所提交内容的完整版权，或已取得合法且足以按本规范授权的许可。
   - **严禁提交任何侵犯第三方版权或知识产权的内容**，包括但不限于未经授权的第三方代码、商业字体、受版权保护的歌曲/音频文件、他人设计的图标、插画或截图。
   - 如确需引入第三方开源组件或素材，必须在 Pull Request 说明中清晰列明其来源、原始许可证及版权声明，以便维护者审核并同步更新 [NOTICE](NOTICE)。

2. **不自动转让版权 / No Automatic Copyright Assignment**
   - 向本仓库提交 Issue、Pull Request 或代码补丁，**不会**导致您的版权自动转让给项目维护者或任何第三方。您始终保留您原创贡献内容的著作权（版权）。

3. **明确的贡献授权范围 / Explicit License Grant Scope**
   - 贡献内容的使用和分发需要基于贡献者的明确授权。
   - 当您向本仓库提交 Pull Request 并同意合入时，即表示您明确同意：**仅按本项目当前 [LICENSE](LICENSE)（非商业使用许可协议）的条款**，授权项目维护者及本软件的下游非商业用户阅读、使用、修改及非商业再分发您的贡献内容。
   - 若您希望附带不同条件，请在提交时以书面方式明确声明。

4. **维护者的商业使用限制 / Restriction on Commercial Use by Maintainers**
   - **项目维护者不会因接受您的 Pull Request 而默认获得您未授予的商业使用权。**
   - 未经相应贡献者另行单独书面授权，项目维护者**不得**将包含该贡献者原创代码的贡献内容用于违反本项目 [LICENSE](LICENSE) 的商业产品或商业化变现项目。

---

## 3. 提交前检查清单 / Pre-Submission Checklist

提交 Pull Request 前，请确认：

- [ ] 您的修改范围聚焦且清晰，不包含无关文件或个人敏感信息（如本地路径、密钥、个人录音文件）；
- [ ] 如涉及 `app/` 代码改动，本地已运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon` 并通过测试；
- [ ] 如涉及 `audio-prototype/` 改动，已运行对应 Python 单元测试；
- [ ] 不包含任何未经授权的第三方代码、字体、音频、图片或视频素材；
- [ ] 在 PR 描述中说明改动目的、验证方式（明确区分单元测试、模拟器或真机环境），并确认您同意按本文件第 2 条的约定提供贡献。

---

## 4. 品牌与衍生分发提醒 / Brand & Derivative Distribution Notice

- 参与贡献不授予您使用 `SingAlarm` 名称、Logo、应用图标或官方身份进行独立发行的权利。
- 如您基于个人 Fork 发布非商业修改版本，请严格遵守 [LICENSE](LICENSE) 与 [BRAND.md](BRAND.md) 的相关规定。
