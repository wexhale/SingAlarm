# BUG-006 外放误计跟唱

负责人授权主控登记与接入。06 阶段 READY，输入版本 e4cf95f，Codex 独占下列两个文件。候选实现及调试样本位于仓库外 /tmp/singalarm-trials.8GivKy。

1. P0 缺陷快修。建议分支 fix/BUG-006-echo，独立工作区 .worktrees/BUG-006。本任务无需共享锁。
2. A01-01 无人唱时持续外放且有效时长保持零，A01-02 真人跟唱可达五秒。
3. 已复核候选基线 4276007 至 e4cf95f 的音频源码无差异，沿用现行音频契约、歌曲模板和采集时钟。
4. 建议白名单为 app/src/main/java/com/singalarm/audio/SingingMatcher.kt 与 app/src/test/java/com/singalarm/audio/SingingMatcherTest.kt。
5. 禁写 team/、Gradle、模板、数据契约和其他文件。
6. 候选搜索范围为播放位置前 600 ms 至后 40 ms。对齐后拟合八系数回声滤波器，按原门槛检测残差。480 ms 内至少 240 ms 匹配时，计入窗口中尚未计入的匹配时间；暂停、跳播、采样缺口须断开窗口。
7. 同条件回放三份采样，无人唱全程零计时，两份含跟唱样本可达到五秒；混合样本另核对安静片段。覆盖重复帧、短帧、暂停恢复、单次解锁和既有设置，评估真机采集线程每帧耗时。
8. 运行 ./gradlew :app:assembleDebug :app:testDebugUnitTest --offline --no-daemon，比较 Kotlin 与离线回放。用其他歌曲和外放音量复验。
9. 提交修复与测试、执行报告、回放和耗时证据，08 结论交负责人确认。
10. 契约变更或白名单冲突交主控；构建或测试失败依项目执行协议续修与报告。
