# SingAlarm · 跟唱闹钟

**唱对了，才算真正醒来。**

用你喜欢的歌叫醒你。点一下、滑一下都关不掉，**要跟着旋律唱满设定秒数（默认 10 秒），闹钟才会停。**

`Android 12+` · `本地离线` · `Kotlin / Jetpack Compose`

---

## 面向谁

最适合**一关闹钟就会倒头再睡、早上又可以出声的年轻上班族和学生**（自己住或有独立房间）。

## 核心体验

- **用自己的歌**：支持从手机导入本地音乐，应用会先提取旋律并记住；内置练习曲，装好就能试。
- **唱多久你来定**：每个闹钟可设 1～60 秒，中途换气或停顿，进度不会清零。
- **难度可调**：从“哼个大概”到“按原调唱准”分档可调，也支持纯音量模式。
- **留了退路**：不方便出声时可点击“强制关闭”，答对一道两位数乘法题即可关闭；也支持“几分钟后再响”。
- **完全离线**：音高与旋律识别均在本地完成，无需联网，不保存或上传日常跟唱录音。

## 界面预览与演示

| 首页 | 响铃跟唱页 |
| :---: | :---: |
| <img src="assets/home-on-graphite.png" width="260" alt="SingAlarm 首页" /> | <img src="assets/ring-ready.png" width="260" alt="SingAlarm 响铃跟唱页" /> |

- **演示视频**：[singalarm-promo.mp4](assets/singalarm-promo.mp4)

## 项目结构

- `app/`：Android 应用源码、系统调度与单测/仪器测试
- `audio-prototype/`：音频算法离线实验脚本与测试数据
- `gradle/`、`build.gradle.kts`、`settings.gradle.kts`：Gradle 构建配置

## 本地构建与测试

### 环境要求
- JDK 17+
- Android SDK（在根目录 `local.properties` 中配置 `sdk.dir`）
- Python 3（仅运行 `audio-prototype/` 离线测试时需要）

### 常用命令

```bash
# 运行 Android 单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
```
