<div align="center">

# SingAlarm · 跟唱闹钟

**唱对了，才算真正醒来**

> 用你喜欢的歌叫醒你。点一下、滑一下都关不掉，<br/>
> **要跟着旋律唱满几秒（默认 10 秒），它才会停。**

`Android 12+` · `本地离线` · `Kotlin / Jetpack Compose` · `Source Available · 仅限非商业使用` · [最新调试版 v0.1.0](https://github.com/wexhale/SingAlarm/releases/latest)

[下载体验 (Releases)](https://github.com/wexhale/SingAlarm/releases/latest) · [界面预览](#界面预览与演示) · [核心体验](#核心体验) · [许可与版权](#许可与版权说明--license--legal)

</div>

---

## 下载与体验

当前已在 [GitHub Releases](https://github.com/wexhale/SingAlarm/releases) 发布早期调试版 **[v0.1.0](https://github.com/wexhale/SingAlarm/releases/tag/v0.1.0)**，可以直接下载安装包在真机体验：

1. 前往 [Releases 页面](https://github.com/wexhale/SingAlarm/releases/latest) 下载 `app-debug.apk` 到 **Android 12+** 手机安装。
2. 首次使用时，按提示授予 **麦克风**、**通知** 与 **闹钟 / 悬浮窗** 相关权限。
3. 应用内置一首练习曲，装好即可直接试唱，也可以导入手机里的本地音乐。

> [!NOTE]
> **当前进度**：核心功能均已进入 `v0.1.0` 早期调试版，但**尚未正式发布**。目前仅在荣耀手机上做过真机测试，真机外放环境下的跟唱识别效果、锁屏响铃以及其他品牌机型的适配仍在持续复测与调整中。
>
> **使用与渠道提醒**：本项目为源代码公开、**仅限非商业使用**的软件（[LICENSE](LICENSE)），请勿用于任何商业用途。唯一官方发布入口为 [GitHub Releases](https://github.com/wexhale/SingAlarm/releases)，请勿轻信第三方渠道分发的安装包。

---

## 界面预览与演示

| 首页                                                                       | 响铃跟唱页                                                                 |
|:------------------------------------------------------------------------:|:---------------------------------------------------------------------:|
| <img src="assets/home-on-graphite.png" width="260" alt="SingAlarm 首页" /> | <img src="assets/ring-ready.png" width="260" alt="SingAlarm 响铃跟唱页" /> |

- **演示视频**：[singalarm-promo.mp4](assets/singalarm-promo.mp4)

---

## 我们想解决的问题

闹钟响了，你伸手按掉，翻个身又睡着。醒来已经迟到，甚至不记得自己关过闹钟。

问题不在闹钟不够响，而在于**关掉它太容易了**，迷迷糊糊也能做到。叫你醒是一回事，让你真正醒过来是另一回事。

### 谁最需要它

> **一关闹钟就会倒头再睡、早上又可以出声的年轻上班族和学生。** 自己住，或者有自己的房间。

如果你和室友同住一间、在宿舍，或者早上不方便开口，它现在还不太适合你。

### 现有方案缺了什么

| 常见做法              | 没解决的问题           |
| ----------------- | ---------------- |
| 定 5 个闹钟，每隔 5 分钟一个 | 每次都是顺手按掉，越按越熟练   |
| 反复按“稍后提醒”         | 睡眠被切得零零碎碎，起来反而更困 |
| 换一首更吵的铃声          | 吓醒了一下，但没过几天就听习惯了 |
| 把手机放远一点           | 走过去按掉，再走回床上      |

手机自带闹钟太容易关，迷迷糊糊就能按掉；而“做算术、摇手机”这类任务闹钟虽然需要动脑，但早上一睁眼就像在受罚。两者都没顾上一件事：**醒来这段时间可以不难受。**

---

## SingAlarm 的做法

> **一个响起你喜欢的歌、需要你开口跟着唱，才能真正关掉的闹钟。**

开口唱歌，需要你吸气、出声、跟上节奏。这几件事很难在半睡半醒的时候做到，而且唱的是你自己选的歌。

**一次起床是这样的：**

```text
到点亮屏，播放你选的歌  →  按住圆环向右滑，开始跟唱  →  看着两条声波对上
        →  唱满设定秒数  →  闹钟自动关闭
```

## 核心体验

- **用自己的歌**：从手机里导入本地音乐，应用会先把旋律“听”一遍并记下来。还内置一首练习曲，装好就能试。
- **唱多久，你来定**：每个闹钟可以设 1～60 秒。中途换气、停一下，进度都不会清零，接着唱就行。
- **难度可调**：从“哼个大概就行”到“按原调唱准”分几档。实在唱不准，也可以只看音量。
- **光放歌不算**：设计上，手机外放的原曲不会被当成你在唱。
- **留了退路**：嗓子不舒服？可以点“强制关闭”，答对一道两位数乘法题才能关。也支持“几分钟后再响”。
- **只在手机里**：识别都在本机完成，不用联网。日常跟唱不保存录音，也不上传。

## 和替代方案比一比

|          | 手机自带闹钟 | 做任务才能关的闹钟 | **SingAlarm** |
| -------- | ------ | --------- | ------------- |
| 关掉要做什么   | 点一下    | 做题、摇手机等   | **跟着旋律唱几秒**   |
| 迷迷糊糊能关掉吗 | 能      | 比较难       | 比较难           |
| 起床的感受    | 平淡     | 像在受罚      | 唱的是自己选的歌      |
| 不方便出声的时候 | 没影响    | 没影响       | 需要用“强制关闭”     |

最后一行就是它的代价：**它需要你能出声。** 我们不回避这一点，所以先只服务能出声的人。

---

## 当前重点与阶段边界

先把“唱着关掉闹钟”这一件事做稳，其余的往后放。

**现阶段集中做四件事：**

1. 跟唱识别准不准、松紧合不合适
2. 铃声能不能准时、稳定地响起
3. 锁屏和后台时会不会出问题
4. 不同手机上表现是否一致

| 暂时不做                   | 原因               |
| ---------------------- | ---------------- |
| 新的闹钟花样（天气、睡眠记录、新的解锁玩法） | 核心体验还没在真机上验证完    |
| 更聪明的识歌：分开人声和伴奏、跟唱纯音乐   | 已有方案，但技术难度高，先放一放 |
| 新主题、新动画、整体改版           | 现在的样子够用          |
| 账号、云同步、在线曲库、分享         | 和“叫醒你”没有直接关系     |
| iPhone 版、照顾所有使用场景      | 先服务好一类人          |

### 怎么判断方向对了

我们最看重的一个验证指标是 **跟唱关闭率**：**所有响起的跟唱闹钟里，最后是靠“唱完”关掉的比例**（强制关闭、一直再响直到结束、中途把跟唱关掉都不算）。

它同时反映两件事：**识别靠不靠谱**（唱了却总不通过，比例上不去）与 **用户愿不愿意唱**（嫌麻烦去点强制关闭，比例同样会掉）。

> [!IMPORTANT]
> 目前仍处于早期真机内测阶段，尚未积累真实用户数据。后续将结合内测数据建立基线并持续迭代。

---

## 项目结构

- `app/`：Android 应用源码、系统调度与单测 / 仪器测试
- `audio-prototype/`：音频算法离线实验脚本与测试数据
- `assets/`：README 使用的界面截图与演示视频
- `gradle/`、`build.gradle.kts`、`settings.gradle.kts`：Gradle 构建配置
- `LICENSE`、`BRAND.md`、`NOTICE`、`CONTRIBUTING.md`：非商业许可协议、品牌声明、第三方版权清单与贡献规范

---

## 许可与版权说明 / License & Legal

### 许可协议 / License

本项目采用自定义的 **SingAlarm 非商业使用许可协议（Source Available, Non-Commercial Only）**，**并非** OSI 定义的开源软件许可证。详情请阅读完整 [LICENSE](LICENSE)。

- **允许**：个人学习、学术研究、技术交流以及非商业目的的源码阅读、运行、修改与合规再分发。
- **禁止**：未经版权所有者事先书面授权，严禁将本软件或其任何衍生版本用于销售、商业经营、收费服务、广告/订阅变现、集成至商业产品或其他直接/间接商业用途。

This project is released under a **custom Source-Available Non-Commercial License** (not an OSI-approved open-source license). Personal learning, academic research, technical exchange, and non-commercial use/modification are permitted. **Any direct or indirect commercial use is strictly prohibited without prior written authorization from the copyright holder.** See [LICENSE](LICENSE) for full terms.

### 品牌与 Logo 使用说明 / Brand & Logo Policy

`SingAlarm` 项目名称、Logo、应用图标、品牌视觉设计及官方宣传素材独立于软件源代码授权，暂未申请注册商标（请勿使用 `®` 标识）。未经书面许可，不得将其用于其他产品、商业宣传或冒充官方版本与发行渠道。允许在非商业技术讨论与学习交流中合理提及项目名称。详情见 [BRAND.md](BRAND.md)。

The `SingAlarm` name, logo, app icon, visual design, and official promotional assets are separate from the source code license and may not be used for other products, commercial promotion, or impersonation of official releases without prior written permission. No trademark is currently registered. See [BRAND.md](BRAND.md).

### 第三方版权声明 / Third-Party Notices

本项目所依赖的第三方组件（如 AndroidX / Jetpack Compose / Room / Kotlin / Gradle Wrapper 等）、内置字体（Oxanium，SIL OFL 1.1）及演示视频内嵌第三方音频均受其各自原始许可证与版权声明约束，不自动适用本项目自定义许可。完整清单见 [NOTICE](NOTICE) 及应用内 `app/src/main/assets/licenses/`。

Third-party libraries, bundled fonts (Oxanium under SIL OFL 1.1), and third-party audio embedded in the promo video remain under their respective original licenses. See [NOTICE](NOTICE) and `app/src/main/assets/licenses/`.

### 参与贡献 / Contributing

欢迎非商业目的的 Bug 修复、真机适配反馈与技术交流。提交贡献不会自动转让版权，项目维护者也不会默认获得贡献者的商业使用权；请确保提交内容不侵犯任何第三方版权。详见 [CONTRIBUTING.md](CONTRIBUTING.md)。

Non-commercial bug fixes, device feedback, and technical contributions are welcome. Contributions do not transfer copyright, and maintainers do not acquire commercial rights without separate authorization. See [CONTRIBUTING.md](CONTRIBUTING.md).

### 官方仓库与发行渠道 / Official Repository & Releases

- **官方源码仓库 / Official Repository**：https://github.com/wexhale/SingAlarm
- **官方版本发布 / Official Releases**：https://github.com/wexhale/SingAlarm/releases
- **商业与品牌授权联系 / Licensing Contact**：`F_bearing@outlook.com`

---

<div align="center">

**SingAlarm**：让早上第一次开口，成为醒来的开始。

</div>
