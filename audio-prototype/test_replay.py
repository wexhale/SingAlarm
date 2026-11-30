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
