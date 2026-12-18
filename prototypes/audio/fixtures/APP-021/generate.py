"""Generate deterministic APP-021 golden vectors for Kotlin/Python per-slice parity (A21-09)."""
import math
import sys
import zipfile
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))

from replay import RATE, replay_v2  # noqa: E402


def _synth_ref(duration_s, seed):
    rng = np.random.default_rng(seed)
    n = int(RATE * duration_s)
    raw = rng.normal(0.0, 0.18, n)
    t = np.arange(n) / RATE
    sig = raw + 0.12 * np.sin(2 * math.pi * 220 * t) + 0.08 * np.sin(2 * math.pi * 330 * t)
    return np.clip(np.round(sig * 32768), -32768, 32767).astype("<i2")


def _speaker_echo(ref_i16, delay_16k=5328, taps=(0.35, 0.14, -0.07, 0.04)):
    ref = ref_i16 / 32768.0
    ref16 = np.interp(np.arange(len(ref) * 2) / 2, np.arange(len(ref)), ref)
    mic = np.zeros(len(ref16), dtype=np.float64)
    for k, amp in enumerate(taps):
        shift = delay_16k + k
        if shift < len(ref16):
            mic[shift:] += amp * ref16[:len(ref16) - shift]
    return mic


def _harmonic_voice(n_samples, hz_fn, amp=0.35):
    out = np.zeros(n_samples, dtype=np.float64)
    phase = 0.0
    for i in range(n_samples):
        hz = hz_fn(i / 16000.0)
        phase += 2 * math.pi * hz / 16000.0
        out[i] = amp * (0.60 * math.sin(phase) + 0.28 * math.sin(2 * phase) + 0.12 * math.sin(3 * phase))
    return out


def _to_i16(sig):
    return np.clip(np.round(sig * 32768), -32768, 32767).astype("<i2")


def build_cases():
    cases = []

    # 1 & 2: Pure speaker reverb at -333 ms delay
    ref1 = _synth_ref(2.5, seed=11)
    mic1 = _to_i16(_speaker_echo(ref1, delay_16k=5328, taps=(0.35, 0.30, 0.22, -0.18, 0.12)))
    pitches1 = [330.0] * 62
    cases.append(("pure_reverb_v0_d0", ref1, mic1, pitches1, 0, 0, 1000))
    cases.append(("pure_reverb_v0_d5", ref1, mic1, pitches1, 0, 5, 1000))

    # 3: Harmonic vibrato at -333 ms delay, V=0, D=5
    ref2 = _synth_ref(3.2, seed=13)
    mic2_f = _speaker_echo(ref2, delay_16k=5328)
    mic2_f[20800:46400] += _harmonic_voice(
        25600, lambda t: 220.0 * (2 ** ((80.0 * math.sin(2 * math.pi * 5.0 * t)) / 1200.0)), amp=0.32
    )
    mic2 = _to_i16(mic2_f)
    pitches2 = [220.0] * 80
    cases.append(("vibrato_v0_d5", ref2, mic2, pitches2, 0, 5, 800))

    # 4: Off-key +300c at V=0, D=5
    ref3 = _synth_ref(2.8, seed=17)
    mic3_f = _speaker_echo(ref3, delay_16k=5328)
    off_hz = 220.0 * (2 ** (300.0 / 1200.0))
    mic3_f[20800:40000] += _harmonic_voice(19200, lambda _: off_hz, amp=0.35)
    mic3 = _to_i16(mic3_f)
    pitches3 = [220.0] * 70
    cases.append(("offkey_v0_d5", ref3, mic3, pitches3, 0, 5, 1000))

    # 5 & 6: Late entry lower octave at D=35 vs D=80
    ref4 = _synth_ref(3.6, seed=29)
    mic4_f = _speaker_echo(ref4, delay_16k=320)
    mic4_f[25280:35520] += _harmonic_voice(35520 - 25280, lambda _: 110.0, amp=0.35)
    mic4_f[36160:48320] += _harmonic_voice(48320 - 36160, lambda _: 130.0, amp=0.35)
    mic4 = _to_i16(mic4_f)
    pitches4 = []
    for i in range(90):
        t_ms = i * 40
        if 1400 <= t_ms < 2200:
            pitches4.append(220.0)
        elif 2240 <= t_ms < 3000:
            pitches4.append(260.0)
        else:
            pitches4.append(0.0)
    cases.append(("late_std_v20_d35", ref4, mic4, pitches4, 20, 35, 10000))
    cases.append(("strict_low_v20_d80", ref4, mic4, pitches4, 20, 80, 10000))

    # 7: Sing 1s then stop at -333ms delay, V=30, D=30
    ref5 = _synth_ref(3.6, seed=41)
    mic5_f = _speaker_echo(ref5, delay_16k=5328)
    mic5_f[20800:36800] += _harmonic_voice(16000, lambda _: 220.0, amp=0.35)
    mic5 = _to_i16(mic5_f)
    pitches5 = [220.0] * 90
    cases.append(("sing_stop_333ms_v30_d30", ref5, mic5, pitches5, 30, 30, 10000))

    return cases


def main():
    out_dir = Path(__file__).resolve().parent
    app_res_dir = out_dir.parents[2] / "app" / "src" / "test" / "resources" / "APP-021"
    app_res_dir.mkdir(parents=True, exist_ok=True)
    cases = build_cases()
    lines = []
    zip_path = out_dir / "audio.zip"
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for name, ref_i16, mic_i16, pitches, vol, diff, dur_ms in cases:
            zf.writestr(f"{name}_ref.pcm", ref_i16.tobytes())
            zf.writestr(f"{name}_mic.pcm", mic_i16.tobytes())
            model = dict(
                frameMs=40,
                frames=[dict(timeMs=i * 40, hz=(p if p > 0 else None)) for i, p in enumerate(pitches)],
            )
            anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
            res = replay_v2(
                ref_i16 / 32768.0,
                mic_i16 / 32768.0,
                model,
                dict(singVolumeV2=vol, singPitchV2=diff, durationMs=dur_ms),
                anchors,
            )
            slice_tokens = []
            for r in res["trace"]:
                ivs = "&".join(f"{a}-{b}" for a, b in r["intervals"])
                slice_tokens.append(
                    f"{1 if r['valid'] else 0}:{r['totalSamples']}:{1 if r['unlocked'] else 0}:{ivs}"
                )
            p_str = ",".join(str(p) for p in pitches)
            lines.append(f"{name}|{vol}|{diff}|{dur_ms}|{p_str}|{';'.join(slice_tokens)}")
            print(f"generated {name}: slices={len(res['trace'])}, totalSamples={res['totalSamples']}, reached={res['reached']}")
    golden_path = out_dir / "golden.txt"
    golden_path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    (app_res_dir / "audio.zip").write_bytes(zip_path.read_bytes())
    (app_res_dir / "golden.txt").write_text(golden_path.read_text(encoding="utf-8"), encoding="utf-8")
    print(f"copied golden vectors to {app_res_dir}")


if __name__ == "__main__":
    main()
