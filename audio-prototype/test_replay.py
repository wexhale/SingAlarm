import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

from replay import RATE, replay, template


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


class CandidateReplay(unittest.TestCase):
    def test_self_pitch_across_note_and_phrase_boundaries(self):
        from replay import settle
        cents = [0, 60, 80, 100] + [120] * 50
        pitches = [400 * 2**(c/1200) for c in cents]
        model = dict(frameMs=40, frames=[dict(timeMs=i*40, hz=h) for i, h in enumerate(pitches)])
        rows = [dict(clipMs=t, firstSample=t*16, endSample=(t+10)*16, generation=0,
                     hz=pitches[t//40], valid=True, intervals=[]) for t in range(0, len(cents)*40, 10)]
        decisions = []
        settle(rows, model, 100, True, decisions)
        self.assertEqual([p["passed"] for p in decisions], [True, True])

    def test_phrase_volume_credit(self):
        import runpy
        from replay import replay_v2
        vector = runpy.run_path(str(Path(__file__).parent / "fixtures/APP-007/generate.py"))["vector"]
        ref, mic, model, settings, anchors = vector("speaker")
        settings["singPitchV2"] = 1
        mic[3200:4800] += .25 * np.sin(2*np.pi*400*np.arange(1600)/16000)
        mic[4800:11200] += np.tile([.25, -.25], 3200)
        for pitch, expected in [(400, 6400), (530, 0)]:
            for frame in model["frames"]:
                if frame["hz"]:
                    frame["hz"] = pitch
            result = replay_v2(ref, mic, model, settings, anchors)
            self.assertEqual(result["totalSamples"], expected)

        # The 2 s phrase limit splits this continuous template at 2200 ms.
        ref, base, model, settings, anchors = vector("speaker")
        recording = np.tile(base, 3)
        recording[3200:9600] = mic[3200:9600]
        recording[33600:35200] += np.tile([.25, -.25], 800)
        recording[35200:41600] = mic[3200:9600]
        model["frames"] = [dict(timeMs=t, hz=400 if 200 <= t < 2600 else None)
                           for t in range(0, 3000, 10)]
        settings["singPitchV2"] = 1
        result = replay_v2(np.tile(ref, 3), recording, model, settings, anchors)
        intervals = [i for row in result["trace"] for i in row["intervals"]]
        self.assertEqual(intervals, [[s, s+160] for start, end in ((3200, 9600), (33600, 41600))
                                     for s in range(start, end, 160)])

    def test_low_octave(self):
        import runpy
        from replay import replay_v2
        gen = runpy.run_path(str(Path(__file__).parent / "fixtures/APP-007/generate.py"))
        ref, mic, model, settings, anchors = gen["vector"]("speaker")
        t = np.arange(6400) / 16000
        mic[3200:9600] += .25 * np.sin(2*np.pi*80*t)
        for frame in model["frames"]:
            if frame["hz"]:
                frame["hz"] = 160
        settings["singPitchV2"] = 60
        self.assertGreater(replay_v2(ref, mic, model, settings, anchors)["totalSamples"], 5000)

    def test_frozen_cli_vectors(self):
        import tarfile
        root = Path(__file__).parent / "fixtures" / "APP-007"
        with tempfile.TemporaryDirectory() as tmp, tarfile.open(root / "open-vectors.tgz") as archive:
            for entry in json.loads((root / "index.json").read_text()):
                name = entry["trialId"]
                directory = Path(tmp) / name
                directory.mkdir()
                for filename in ("input.json", "reference.wav", "recording.wav", "expected.json"):
                    data = archive.extractfile(f"./{name}/{filename}").read()
                    (directory / filename).write_bytes(data)
                    if filename.endswith(".wav"):
                        self.assertEqual(hashlib.sha256(data).hexdigest(), entry[Path(filename).stem])
                output = directory / "result.json"
                subprocess.run([sys.executable, "-B", Path(__file__).with_name("replay.py"),
                                directory / "reference.wav", directory / "recording.wav",
                                "--trial-id", name, "--output", output], check=True)
                actual = json.loads(output.read_text())
                expected = json.loads((directory / "expected.json").read_text())
                self.assertEqual(actual["phrases"], expected["phrases"])
                self.assertEqual(actual["totalSamples"], entry["totalSamples"])
                self.assertEqual(len(actual["trace"]), len(expected["trace"]))
                for row, golden in zip(actual["trace"], expected["trace"]):
                    for key, value in golden.items():
                        if isinstance(value, float):
                            self.assertAlmostEqual(row[key], value, places=6)
                        else:
                            self.assertEqual(row[key], value)

    def test_open_vectors(self):
        from replay import replay_v2
        import runpy
        root = Path(__file__).parent / "fixtures" / "APP-007"
        fixtures = runpy.run_path(str(root / "generate.py"))
        for name, expected in {
            "speaker": 0, "claps": 1280, "quiet": 0, "octave": 6400,
            "mixed60": 0, "mixed61": 6400, "mixed80": 6400, "one80": 0,
            "high100": 0, "vibrato": 6400, "slow": 6400, "late": 0,
            "drop": 0, "delay": 6400,
        }.items():
            with self.subTest(name=name):
                ref, mic, model, settings, anchors = fixtures["vector"](name)
                baseline = replay_v2(ref, mic, model, settings, anchors)
                self.assertEqual(baseline["totalSamples"], expected)
                self.assertEqual(baseline, replay_v2(ref, mic, model, settings,
                                                     anchors, chunk_size=73))
                if name != "drop":
                    split = [dict(anchors[0], naturalEnd=False),
                             dict(anchors[0], fileSample=3408, firstSample=3408, clipMs=213)]
                    self.assertEqual(baseline, replay_v2(ref, mic, model, settings, split))
