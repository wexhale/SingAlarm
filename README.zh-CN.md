<p align="center"><img src="app/src/main/res/drawable-nodpi/about_clock.png" width="112" alt="SingAlarm 图标：发光声波圆环时钟"></p>
<h1 align="center">SingAlarm</h1>
<p align="center">给 Android 用的跟唱闹钟。<br>用你熟悉的歌叫醒你，开口唱对才会停。</p>
<p align="center">
  <a href="README.md">English</a> ·
  <a href="https://github.com/wexhale/SingAlarm/releases/latest">下载</a> ·
  <a href="#安装">安装</a>
</p>

<p align="center"><img src="assets/videos/singalarm-demo.gif" width="760" alt="SingAlarm 响铃待机、右滑开始跟唱、双声纹实时追赶并唱满 10 秒后自动关闭"></p>

SingAlarm 是一个点一下、滑一下都关不掉的闹钟。到点后，它会播放你从手机里选好的歌；想关掉它，需要按住圆环向右滑，跟着旋律唱满几秒。

全部识别都在本机离线完成：没有账号，没有云同步，也不保存录音。

## 唱满才停

闹钟响起后，按住圆环向右滑动开启麦克风。跟着旋律开口唱，看着两条声波对上——有效跟唱累计达到设定时长（默认 10 秒）后，闹钟会自动关闭。

<p align="center"><img src="assets/screenshots/ring-ready.png" width="260" alt="SingAlarm 响铃页：按住圆环向右滑开始跟唱"></p>

## 它做什么

| | |
| --- | --- |
| **用自己的歌** | 从手机导入本地音频，应用会提前在端侧提取主旋律。内置一首练习曲，装好就能试唱。 |
| **唱多久自己定** | 每个闹钟可设 1～60 秒（默认 10 秒）。中途换气或停顿，已累计的进度不会清零。 |
| **难度可调** | 从“哼个大概”到“按原调唱准”分档可调，实在不想对音高，也可以只看音量。 |
| **光放歌不算** | 设计上避免把手机外放的原曲当成你在唱。 |
| **留了退路** | 嗓子不舒服时，可点**强制关闭**，答对一道两位数乘法题关闭；也支持稍后提醒。 |
| **默认离线** | 旋律提取与跟唱识别全部在本机完成，日常跟唱不保存录音，也不上传。 |

<p align="center"><img src="assets/screenshots/home.png" width="260" alt="SingAlarm 首页：已设定的闹钟列表"></p>

## 手感

- **不会误关。** 顺手点一下没用，必须按住圆环向右滑才会进入跟唱。
- **实时声波反馈。** 基准旋律与你的声音波形同屏律动，唱对的秒数实时推进进度。
- **允许换气。** 中途停顿或重起一句，进度接着累计，不会从头来过。
- **不打扰隐私。** 核心体验全程离线，不依赖网络，数据不出手机。

## 安装

**用发布包。** 前往[发布页](https://github.com/wexhale/SingAlarm/releases/latest)下载最新 APK（当前为早期内测版），安装到 **Android 12+** 手机即可体验。

**从源码构建。** 需要 JDK 17 与 Android SDK（`compileSdk 35`，`minSdk 31`）。

```bash
git clone https://github.com/wexhale/SingAlarm.git
cd SingAlarm && ./gradlew :app:assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 使用

- 首次启动时，按提示授予**麦克风**、**通知**及**闹钟 / 悬浮窗**权限，确保锁屏下能稳定响铃。
- 可先用内置练习曲试唱，再导入手机里的本地音乐。
- 每个闹钟可单独调整跟唱时长、难度与稍后提醒。

## 限制

- 仅支持 Android 12（API 31）及以上系统。
- 需要早上能出声；如果和室友同住或不方便开口，只能依赖**强制关闭**。
- 目前处于早期调试阶段（`v0.1.0`），仅在荣耀手机上做过真机测试。外放环境下的跟唱识别、锁屏响铃及其他品牌机型适配仍在持续复测与调整中。

## 开发

`./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon` 用于构建与运行单测，`python3 scripts/maintenance/doctor.py` 用于检查工作区状态。Android 应用源码在 `app/`，音频算法离线实验在 `prototypes/audio/`，产品文档在 [docs/product/](docs/product/)，文档导航在 [docs/README.md](docs/README.md)，编码代理规则在 [AGENTS.md](AGENTS.md)。

## 反馈与贡献

欢迎通过 [Issues](https://github.com/wexhale/SingAlarm/issues) 提交 Bug、真机适配反馈、音频算法建议或 PR。贡献按 Apache-2.0 授权并遵循 [DCO 1.1](https://developercertificate.org/)（提交信息需带 `Signed-off-by`），详见 [docs/development/贡献指南.md](docs/development/贡献指南.md)。

## 许可证

[Apache-2.0](LICENSE)
