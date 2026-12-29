# SingAlarm 音频离线实验

本目录保存 SingAlarm 跟唱识别的 Python 离线原型、有效跟唱计时器和回归测试，用于验证算法与 Android 端实现的一致性。这里的脚本不参与 APK 构建；Android 端实现位于 `app/src/main/java/com/singalarm/audio/`。

## 环境

- Python 3
- NumPy

```bash
python3 -m pip install numpy
```

## 测试

在仓库根目录运行：

```bash
python3 -m unittest discover -s prototypes/audio
python3 scripts/audio/check_cli.py
```

- `test_timer.py` 覆盖有效跟唱累计、长停顿与重复/独立试次；
- `test_replay.py` 覆盖音高与音量匹配、外放回声、八度、延迟、颤音、跑调拒绝、晚入与中断、参数边界等合成场景；
- `scripts/audio/check_cli.py` 验证 `scripts/audio/pack_trial.py` 与 `replay.py` 的命令行入口、输入哈希校验与失败输出。

## 文件

- `timer.py`：`EffectiveTimer`，按录音时间累计有效跟唱毫秒数，失配与停顿不清零。
- `replay.py`：离线回放与匹配原型，读取 PCM16 WAV 与 `input.json`，输出 JSON 结果。
- `fixtures/APP-021/generate.py`：生成 Kotlin/Python 逐切片一致性用的合成夹具，写入 `app/src/test/resources/APP-021/`。
- `fixtures/APP-007/generate.py`：生成开放式 JVM 回归包到指定目录：
  ```bash
  python3 prototypes/audio/fixtures/APP-007/generate.py <destination>
  ```

所有测试音频均由仓库内脚本确定性合成，不包含个人录音或第三方音乐。第三方依赖与夹具说明见仓库根目录 [NOTICE](../../NOTICE)。

## 许可

本项目代码按 Apache License 2.0 授权，见 [LICENSE](../../LICENSE)。
