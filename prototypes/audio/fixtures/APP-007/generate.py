"""Generate open-label JVM regression bundles: python3 generate.py /tmp/app007."""
import argparse
import hashlib
import json
import wave
from pathlib import Path

import numpy as np


CASES = ("speaker", "claps", "quiet", "octave", "mixed60", "mixed61", "mixed80",
         "one80", "high100", "vibrato", "slow", "late", "drop", "delay")


def quantize(signal):
    return np.rint(signal * 32768).astype("<i2")


def vector(name):
    if name not in CASES:
        raise ValueError(name)
    rng = np.random.default_rng(7001)
    reference = rng.integers(-3000, 3001, 8000) / 32768
    delay = 480 if name == "delay" else 0
    mic = .5 * np.interp((np.arange(16000)-delay)/2, np.arange(8000), reference, left=0)
    anchors = [dict(fileSample=0, firstSample=0, generation=0, clipMs=0, naturalEnd=True)]
    model = dict(frameMs=10, frames=[])
    tones = (400, 500, 600, 700)
    difficulty = {"speaker": 0, "claps": 0, "quiet": 0, "mixed61": 61,
                  "mixed80": 80, "one80": 80, "high100": 100, "vibrato": 100}.get(name, 60)
    for ms in range(0, 1000, 10):
        hz = tones[(ms-200)//100] if 200 <= ms < 600 else None
        model["frames"].append(dict(timeMs=ms, hz=hz))
    if name == "claps":
        for start in (3200, 4160):
            mic[start:start+640] += rng.choice([-.22,.22], 640)
    elif name != "speaker":
        for i, tone in enumerate(tones):
            start = delay + 3200 + i*1600 + {"slow": 800, "late": 2400}.get(name, 0)
            hz = tone
            if (name == "octave" or name.startswith("mixed") and i >= 2 or
                    name == "one80" and i >= 1):
                hz /= 2
            if name == "high100":
                hz *= 2
            t = np.arange(1600)/16000
            phase = 2*np.pi*hz*t
            if name == "vibrato":
                phase += hz*.012/6 * np.sin(2*np.pi*6*t)
            amplitude = .002 if name == "quiet" else .24
            mic[start:start+1600] += amplitude*np.sin(phase+.3)
    if name == "drop":
        mic = np.r_[mic[:6400], mic[6560:]]
        anchors[0]["naturalEnd"] = False
        anchors.append(dict(fileSample=6400, firstSample=6560, clipMs=410,
                            generation=1, naturalEnd=True))
    return reference, quantize(mic)/32768, model, dict(singVolumeV2=0, singPitchV2=difficulty), anchors


def write_bundle(root, name):
    import sys
    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
    from replay import CANDIDATE, replay_v2
    ref, mic, model, settings, anchors = vector(name)
    directory = root / name
    directory.mkdir(parents=True, exist_ok=True)
    manifest = dict(version=2, parameterVersion=CANDIDATE, trialId=name,
                    settings=settings, anchors=anchors, template=model)
    for role, signal, rate in (("reference", ref, 8000), ("recording", mic, 16000)):
        path = directory / (role+".wav")
        with wave.open(str(path), "wb") as out:
            out.setparams((1, 2, rate, len(signal), "NONE", "not compressed"))
            out.writeframes(quantize(signal).tobytes())
        manifest[role] = dict(file=path.name, sha256=hashlib.sha256(path.read_bytes()).hexdigest())
    (directory/"input.json").write_text(json.dumps(manifest))
    result = replay_v2(ref, mic, model, settings, anchors)
    (directory/"expected.json").write_text(json.dumps(result, allow_nan=False))
    return dict(trialId=name, parameterVersion=CANDIDATE, totalSamples=result["totalSamples"],
                reference=manifest["reference"]["sha256"], recording=manifest["recording"]["sha256"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    index = [write_bundle(args.destination, name) for name in CASES]
    (args.destination/"index.json").write_text(json.dumps(index, indent=2)+"\n")
