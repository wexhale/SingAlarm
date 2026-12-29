<p align="center"><img src="app/src/main/res/drawable-nodpi/about_clock.png" width="112" alt="SingAlarm icon: a glowing waveform clock ring"></p>
<h1 align="center">SingAlarm</h1>
<p align="center">A sing-to-dismiss alarm clock for Android.<br>Pick a song you know, and sing along until it stops.</p>
<p align="center">
  <a href="README.zh-CN.md">中文说明</a> ·
  <a href="https://github.com/wexhale/SingAlarm/releases/latest">Download</a> ·
  <a href="#install">Install</a>
</p>

<p align="center"><img src="assets/videos/singalarm-demo.gif" width="760" alt="SingAlarm ringing, sliding to start singing, matching live voice and reference waveforms, and automatically dismissing once 10 seconds are reached"></p>

SingAlarm is an alarm clock that a tap or swipe will not silence. When it goes off, it plays a song you chose from your phone; to turn it off, you hold the ring, slide to start, and sing along with the melody for a few seconds.

Everything runs offline on your phone: no accounts, no cloud sync, no recordings saved.

## Sing to stop

When the alarm rings, hold the ring and slide right to open the microphone. Sing along as the two waveforms line up—once your matched singing reaches the target duration (10 seconds by default), the alarm stops on its own.

<p align="center"><img src="assets/screenshots/ring-ready.png" width="260" alt="SingAlarm ringing screen ready to slide and start singing"></p>

## What it does

| | |
| --- | --- |
| **Your own songs** | Import local audio from your phone; SingAlarm extracts the melody on-device ahead of time. A built-in practice track is included so you can try it right away. |
| **Singing duration** | Set anywhere from 1 to 60 seconds per alarm (10 seconds by default). Pausing to catch your breath does not reset your progress. |
| **Difficulty** | Choose how strict pitch matching should be—from humming roughly along to staying on key, or volume-only if you prefer. |
| **Speaker rejection** | Designed so the song playing through your phone speaker is not mistaken for your voice. |
| **Fallback & snooze** | Lost your voice? Tap **Force dismiss** and solve a two-digit multiplication problem instead, or snooze for a few minutes. |
| **Offline by default** | Melody extraction and singing recognition stay on the device. Daily singing audio is never saved or uploaded. |

<p align="center"><img src="assets/screenshots/home.png" width="260" alt="SingAlarm home screen showing scheduled alarms"></p>

## How it feels

- **Deliberate start.** A quick tap does nothing; you hold the ring and slide right to begin singing.
- **Live waveform feedback.** Reference and voice waveforms move side by side as matched seconds fill the bar.
- **Forgiving pauses.** Catch your breath or restart a line—progress accumulates instead of resetting to zero.
- **Quiet about your data.** Everything happens locally with no network required.

## Install

**From a release.** Download the latest APK from the [releases page](https://github.com/wexhale/SingAlarm/releases/latest) (currently early preview build) and install it on an **Android 12+** device.

**From source.** Needs JDK 17 and the Android SDK (`compileSdk 35`, `minSdk 31`).

```bash
git clone https://github.com/wexhale/SingAlarm.git
cd SingAlarm && ./gradlew :app:assembleDebug
```

The APK is built to `app/build/outputs/apk/debug/app-debug.apk`.

## Use

- On first launch, grant **Microphone**, **Notifications**, and **Alarms & reminders / Display over other apps** so alarms ring reliably on the lock screen.
- Try the built-in practice track first, or import any local music file from your phone.
- Set singing duration, difficulty, and snooze per alarm.

## Limits

- Android 12 (API 31) and above only.
- Requires being able to sing out loud—if you share a room or cannot make noise in the morning, you will need to rely on **Force dismiss**.
- Early debug stage (`v0.1.0`): so far tested on Honor devices. Speaker-playback rejection, lock-screen ringing, and behavior across other manufacturers are still being tested and tuned.

## Develop

`./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon` builds the debug APK and runs unit tests; `python3 scripts/maintenance/doctor.py` checks workspace health. Android app code lives in `app/`, offline audio experiments in `prototypes/audio/`, product docs in [docs/product/](docs/product/), the documentation index in [docs/README.md](docs/README.md), and rules for coding agents in [AGENTS.md](AGENTS.md).

## Issues and contributions

Bug reports, device-compatibility feedback, audio algorithm ideas, and pull requests are welcome on the [issues page](https://github.com/wexhale/SingAlarm/issues). Contributions are licensed under Apache-2.0 and follow [DCO 1.1](https://developercertificate.org/) (`Signed-off-by` in commits); see [docs/development/贡献指南.md](docs/development/贡献指南.md).

## License

[Apache-2.0](LICENSE)
