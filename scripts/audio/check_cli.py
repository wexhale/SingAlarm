"""Independent CLI integration check, run with Python 3 and numpy."""
import json
import shutil
from pathlib import Path
import subprocess
import sys
import tempfile
import wave

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / "scripts/audio/pack_trial.py"
REPLAY = ROOT / "prototypes/audio/replay.py"
RATE = 8000


def wav(path, values):
    with wave.open(str(path), "wb") as stream:
        stream.setparams((1, 2, RATE, 0, "NONE", ""))
        stream.writeframes(np.rint(values * 32767).astype("<i2").tobytes())


def check(directory):
    t = np.arange(11 * RATE) / RATE
    reference = .23 * np.sin(2 * np.pi * 220 * t)
    reference += np.random.default_rng(2026).normal(0, .02, t.size)
    ref = directory / "ref.wav"
    mic = directory / "mic.wav"
    conditions = directory / "conditions.json"
    wav(ref, reference)
    for trial, voice, expected in [("T1", 0, None), ("T2", .10, 10100),
                                    ("T3", .10, None)]:
        recording = .5 * reference + voice * np.sin(2 * np.pi * 230 * t)
        if trial == "T3":
            recording = recording[:RATE]
        wav(mic, np.r_[np.zeros(800), recording, np.zeros(160)])
        conditions.write_text(json.dumps(dict(trialId=trial, song="fixture", device="CPU",
            microphone="synthetic", volume="fixed", distance="N/A", effects="none",
            calibration="synthetic-floor", parameterVersion="p00-baseline-1", phase="debug",
            group="QA-only", observation="synthetic", interruption=None,
            clipStartMs=0, clipEndMs=11000)))
        subprocess.run([sys.executable, PACK, "--conditions", conditions, "--source", ref,
                        "--reference", ref, "--recording", mic, "--output", directory], check=True)
        bundle = directory / trial / "replay"
        manifest = json.loads((bundle / "input.json").read_text())
        assert "group" not in manifest and manifest["version"] == 1
        output = directory / (trial + ".json")
        run = subprocess.run([sys.executable, REPLAY, bundle / manifest["reference"]["file"],
            bundle / manifest["recording"]["file"], "--trial-id", manifest["trialId"],
            "--min-dbfs", "-30", "--output", output])
        result = json.loads(output.read_text())
        assert result["trialId"] == trial
        if trial == "T3":
            assert run.returncode == 1 and result["status"] == "failed"
            assert "incomplete recording" in result["error"]
        else:
            assert run.returncode == 0 and result["status"] == "complete"
            assert result["offsetMs"] == 100 and result["unlockedAtMs"] == expected
        print(trial, result["status"], result.get("unlockedAtMs"))

    bundle = directory / "T1/replay"
    recording = bundle / "recording.wav"
    for trial_id, reason in [("T2", "trialId mismatch"), ("T1", "recording sha256 mismatch")]:
        if trial_id == "T1":
            shutil.copyfile(directory / "T2/replay/recording.wav", recording)
        output = directory / ("rejected-" + trial_id + ".json")
        run = subprocess.run([sys.executable, REPLAY, bundle / "reference.wav", recording,
            "--trial-id", trial_id, "--min-dbfs", "-30", "--output", output])
        result = json.loads(output.read_text())
        assert run.returncode == 1 and result["status"] == "failed"
        assert result["error"] == "input.json " + reason and "trace" not in result


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as work:
        check(Path(work))
