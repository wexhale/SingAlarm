import hashlib
import json
import math
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

from replay import (
    CANDIDATE,
    RATE,
    fundamental,
    replay,
    replay_v2,
    score_phrase,
    template,
    tol_cents,
)


def _synth_ref(duration_s=3.5, seed=7):
    rng = np.random.default_rng(seed)
    n = int(RATE * duration_s)
    raw = rng.normal(0.0, 0.18, n)
    t = np.arange(n) / RATE
    sig = raw + 0.12 * np.sin(2 * math.pi * 220 * t) + 0.08 * np.sin(2 * math.pi * 330 * t)
    pcm = np.clip(np.round(sig * 32768), -32768, 32767).astype(np.int16)
    return pcm / 32768.0


def _speaker_echo(ref8k, delay_16k=5328, taps=(0.35, 0.14, -0.07, 0.04)):
    """Simulate real Android speaker-to-mic loop delay (default 333 ms = 5328 samples @ 16 kHz)."""
    ref16 = np.interp(np.arange(len(ref8k) * 2) / 2, np.arange(len(ref8k)), ref8k)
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


def _quantize(sig):
    return np.clip(np.round(sig * 32768), -32768, 32767).astype(np.int16) / 32768.0


class SyntheticReplay(unittest.TestCase):
    def test_invalid_bundle_writes_failed_run(self):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            reference = directory / "reference.wav"
            recording = directory / "recording.wav"
            reference.write_bytes(b"reference")
            recording.write_bytes(b"recording")
            manifest = {"version": 1, "trialId": "T001"}
            for path in (reference, recording):
                manifest[path.stem] = {"file": path.name,
                                       "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}
            for field, value, error in [
                ("version", 2, "version"), ("trialId", "T002", "trialId"),
                ("reference.file", "wrong.wav", "reference filename"),
                ("recording.file", "wrong.wav", "recording filename"),
                ("reference.sha256", "abc", "reference sha256"),
                ("recording.sha256", "abc", "recording sha256"),
            ]:
                with self.subTest(field=field):
                    edited = json.loads(json.dumps(manifest))
                    parent, _, name = field.rpartition(".")
                    (edited[parent] if parent else edited)[name] = value
                    (directory / "input.json").write_text(json.dumps(edited))
                    output = directory / (field + ".json")
                    run = subprocess.run([sys.executable, "-B", Path(__file__).with_name("replay.py"),
                                          reference, recording, "--trial-id", "T001",
                                          "--min-dbfs", "-30", "--output", output], capture_output=True)
                    self.assertEqual(run.returncode, 1)
                    result = json.loads(output.read_text())
                    self.assertEqual(result["status"], "failed")
                    self.assertIn(error, result["error"])

    def test_echo_and_pitched_residual(self):
        t = np.arange(RATE * 11) / RATE
        vocal = .2 * np.sin(2 * np.pi * 220 * t)
        reference = vocal + np.random.default_rng(1).normal(0, .025, len(t))
        model = template(vocal, "synthetic")
        for hz, amplitude, unlock in [(230, 0, False), (230, .09, True),
                                      (330, .09, False), (230, .001, False)]:
            with self.subTest(hz=hz, amplitude=amplitude):
                residual = amplitude * np.sin(2 * np.pi * hz * t)
                recording = np.r_[np.zeros(800), .5 * reference + residual, np.zeros(400)]
                result = replay(reference, recording, model, -30)
                self.assertEqual(result["offsetMs"], 100)
                self.assertEqual(result["driftMs"], 0)
                self.assertEqual(result["unlockedAtMs"], 10100 if unlock else None)

    def test_unusable_template(self):
        with self.assertRaisesRegex(ValueError, "no usable pitch"):
            template(np.zeros(RATE), "silence")


class App021CandidateReplay(unittest.TestCase):
    def test_parameter_version_and_tolerance_endpoints(self):
        self.assertEqual(CANDIDATE, "app-021-candidate-1")
        self.assertAlmostEqual(tol_cents(1), 150.0, places=6)
        self.assertAlmostEqual(tol_cents(30), 120.0, places=6)
        self.assertAlmostEqual(tol_cents(31), 120.0, places=6)
        self.assertAlmostEqual(tol_cents(60), 85.0, places=6)
        self.assertAlmostEqual(tol_cents(61), 85.0, places=6)
        self.assertAlmostEqual(tol_cents(100), 50.0, places=6)

    def test_pure_speaker_reverb_333ms_delay_zero_credit(self):
        # Real Android -333 ms loop delay + heavy reverb must lock cleanly and credit 0
        ref = _synth_ref(3.0, seed=11)
        mic = _quantize(_speaker_echo(ref, delay_16k=5328, taps=(0.35, 0.30, 0.22, -0.18, 0.12)))
        model = dict(frameMs=40, frames=[dict(timeMs=i * 40, hz=330.0) for i in range(75)])
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        for diff in (0, 5, 30, 35):
            with self.subTest(difficulty=diff):
                res = replay_v2(ref, mic, model,
                                dict(singVolumeV2=0, singPitchV2=diff, durationMs=1000), anchors)
                self.assertEqual(res["totalSamples"], 0)
                self.assertFalse(res["reached"])
                # Verify GCC-PHAT locked onto -333 ms!
                locked_offs = [r["offsetMs"] for r in res["trace"] if r["offsetMs"] is not None]
                self.assertGreater(len(locked_offs), 100)
                self.assertAlmostEqual(locked_offs[-1], -333.0, delta=1.5)

    def test_harmonic_voice_vibrato_low_difficulty_unlocks(self):
        # A21-02: real -333ms delay, harmonic voice + +-80c vibrato, V=0, D=5
        ref = _synth_ref(3.5, seed=13)
        mic = _speaker_echo(ref, delay_16k=5328)
        start_s = 20800  # 1.3s (after 0.5s GCC-PHAT + 0.5s calibration)
        dur_s = 28800    # 1.8s continuous singing
        voice = _harmonic_voice(dur_s, lambda t: 220.0 * (2 ** ((80.0 * math.sin(2 * math.pi * 5.0 * t)) / 1200.0)), amp=0.32)
        mic[start_s:start_s + dur_s] += voice
        mic = _quantize(mic)
        model = dict(frameMs=40, frames=[dict(timeMs=i * 40, hz=220.0) for i in range(87)])
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=0, singPitchV2=5, durationMs=1000), anchors)
        self.assertTrue(res["reached"])
        self.assertEqual(res["totalSamples"], 16000)
        # Chunk-size invariance
        res2 = replay_v2(ref, mic, model, dict(singVolumeV2=0, singPitchV2=5, durationMs=1000),
                         anchors, chunk_size=320)
        self.assertEqual(res, res2)

    def test_off_key_singing_rejected_at_low_difficulty(self):
        # A21-04: +300 cents off-key must credit 0
        ref = _synth_ref(3.0, seed=17)
        mic = _speaker_echo(ref, delay_16k=5328)
        off_hz = 220.0 * (2 ** (300.0 / 1200.0))
        mic[20800:40000] += _harmonic_voice(19200, lambda _: off_hz, amp=0.35)
        mic = _quantize(mic)
        model = dict(frameMs=40, frames=[dict(timeMs=i * 40, hz=220.0) for i in range(75)])
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=0, singPitchV2=5, durationMs=1000), anchors)
        self.assertEqual(res["totalSamples"], 0)

    def test_yin_high_octave_1320hz_and_out_of_band_rejection(self):
        t = np.arange(640) / 16000.0
        sig = 0.25 * np.sin(2 * math.pi * 1320.0 * t) + 0.35 * np.sin(2 * math.pi * 4500.0 * t)
        hz = fundamental(sig)
        self.assertIsNotNone(hz)
        self.assertAlmostEqual(hz, 1320.0, delta=25.0)
        sig65 = 0.30 * np.sin(2 * math.pi * 65.5 * t)
        hz65 = fundamental(sig65)
        self.assertIsNotNone(hz65)
        self.assertAlmostEqual(hz65, 65.5, delta=3.0)

    def test_monotonicity_60_to_61_and_octave_strictness(self):
        notes = [[i * 100, (i + 1) * 100, 220.0] for i in range(10)]
        matches = [[220.0]] * 3 + [[110.0]] * 3 + [[300.0]] * 4
        self.assertFalse(score_phrase(notes, matches, 60))
        self.assertFalse(score_phrase(notes, matches, 61))
        low_matches = [[110.0]] * 10
        self.assertTrue(score_phrase(notes, low_matches, 60))
        self.assertFalse(score_phrase(notes, low_matches, 80))

    def test_relaxed_sliding_window_no_interlude_backfill(self):
        ref = _synth_ref(3.0, seed=23)
        mic = _speaker_echo(ref, delay_16k=320)  # -20 ms
        mic[20800:44800] += _harmonic_voice(24000, lambda _: 220.0, amp=0.35)
        mic = _quantize(mic)
        frames = [dict(timeMs=i * 40, hz=220.0 if 1800 <= i * 40 < 1960 else None) for i in range(75)]
        model = dict(frameMs=40, frames=frames)
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=0, singPitchV2=1, durationMs=10000), anchors)
        all_intervals = [iv for r in res["trace"] for iv in r["intervals"]]
        self.assertGreater(len(all_intervals), 0)
        for a, b in all_intervals:
            clip_ms = (a - 320) / 16.0
            self.assertGreaterEqual(clip_ms, 1800.0 - 100.0)
            self.assertLessEqual(clip_ms, 1960.0 + 170.0)

    def test_standard_mode_late_entry_and_cross_phrase_unique_intervals(self):
        ref = _synth_ref(3.8, seed=29)
        mic = _speaker_echo(ref, delay_16k=320)
        # Phrase 1: 1400..2200ms (220Hz), rest 2200..2240ms, Phrase 2: 2240..3000ms (260Hz)
        # Late entry 160ms into phrase 1, singing lower octave 110Hz then 130Hz
        mic[25280:35520] += _harmonic_voice(35520 - 25280, lambda _: 110.0, amp=0.35)
        mic[36160:48320] += _harmonic_voice(48320 - 36160, lambda _: 130.0, amp=0.35)
        mic = _quantize(mic)
        frames = []
        for i in range(95):
            t_ms = i * 40
            if 1400 <= t_ms < 2200:
                hz = 220.0
            elif 2240 <= t_ms < 3000:
                hz = 260.0
            else:
                hz = None
            frames.append(dict(timeMs=t_ms, hz=hz))
        model = dict(frameMs=40, frames=frames)
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=20, singPitchV2=35, durationMs=10000), anchors)
        self.assertEqual([p["passed"] for p in res["phrases"]], [True, True])
        ivs = sorted([iv for r in res["trace"] for iv in r["intervals"]])
        for (a1, b1), (a2, b2) in zip(ivs, ivs[1:]):
            self.assertLessEqual(b1, a2)

    def test_claps_mode_zero_difficulty(self):
        ref = _synth_ref(2.5, seed=31)
        mic = _speaker_echo(ref, delay_16k=5328)
        rng = np.random.default_rng(99)
        mic[22400:25600] += rng.normal(0.0, 0.38, 3200)
        mic = _quantize(mic)
        model = dict(frameMs=40, frames=[dict(timeMs=i * 40, hz=220.0) for i in range(62)])
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=0, singPitchV2=0, durationMs=10000), anchors)
        self.assertGreaterEqual(res["totalSamples"], 1600)

    def test_sing_then_stop_333ms_delay_freezes_progress(self):
        # Real-device regression (V=30, D=30, -333ms delay): 1.3s silent -> 1.0s sing -> 1.5s silent
        ref = _synth_ref(4.0, seed=41)
        mic = _speaker_echo(ref, delay_16k=5328)
        mic[20800:36800] += _harmonic_voice(16000, lambda _: 220.0, amp=0.35)
        mic = _quantize(mic)
        model = dict(frameMs=40, frames=[dict(timeMs=i * 40, hz=220.0) for i in range(100)])
        anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0.0, naturalEnd=True)]
        res = replay_v2(ref, mic, model, dict(singVolumeV2=30, singPitchV2=30, durationMs=10000), anchors)
        before_sing = next(r["totalSamples"] for r in res["trace"] if r["firstSample"] == 20640)
        after_sing = next(r["totalSamples"] for r in res["trace"] if r["firstSample"] == 38400)
        self.assertEqual(before_sing, 0)
        self.assertGreater(after_sing, 10000)
        self.assertEqual(res["totalSamples"], after_sing)


if __name__ == "__main__":
    unittest.main()
