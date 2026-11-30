"""Package an acquired T-001 trial for offline replay and separate QA review."""
import argparse
import hashlib
import json
import os
import re
import shutil
import tempfile
import wave
from pathlib import Path


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def inspect_wav(path):
    with wave.open(str(path), "rb") as wav:
        frames = wav.getnframes()
        width, channels = wav.getsampwidth(), wav.getnchannels()
        if width != 2 or wav.getframerate() < 8000:
            raise ValueError(f"{path.name}: replay requires PCM16 WAV at 8 kHz or higher")
        if not frames:
            raise ValueError(f"empty WAV: {path.name}")
        wav.setpos(frames - 1)
        if len(wav.readframes(1)) != width * channels:
            raise ValueError(f"truncated WAV: {path.name}")
        return dict(file=path.name, sha256=sha256(path), frames=frames,
                    sampleRateHz=wav.getframerate(), channels=channels, sampleBytes=width)


def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def package(args):
    meta = json.loads(args.conditions.read_text(encoding="utf-8"))
    required = ("trialId", "song", "device", "microphone", "volume", "distance",
                "effects", "calibration", "parameterVersion", "phase", "group",
                "observation", "interruption", "clipStartMs", "clipEndMs")
    if not isinstance(meta, dict) or any(key not in meta for key in required):
        raise ValueError("missing conditions fields; see the capture guide")
    trial = meta["trialId"]
    if not isinstance(trial, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]*", trial):
        raise ValueError("invalid trialId")
    if meta["phase"] not in ("debug", "formal"):
        raise ValueError("phase must be debug or formal")
    start, end = meta["clipStartMs"], meta["clipEndMs"]
    if type(start) is not int or type(end) is not int or not 0 <= start < end:
        raise ValueError("invalid clip times")
    args.output.mkdir(parents=True, exist_ok=True)
    dest = args.output / trial
    if dest.exists():
        raise ValueError(f"trialId already exists: {trial}")
    with tempfile.TemporaryDirectory(dir=args.output) as staging:
        bundle = Path(staging) / trial
        replay = bundle / "replay"
        replay.mkdir(parents=True)
        files = {}
        for name, source in (("reference", args.reference), ("recording", args.recording)):
            target = replay / (name + ".wav")
            shutil.copyfile(source, target)
            files[name] = inspect_wav(target)
        ref = files["reference"]
        if abs(ref["frames"] * 1000 / ref["sampleRateHz"] - (end - start)) > 1:
            raise ValueError("reference duration differs from the declared clip")
        public = {key: meta[key] for key in ("trialId", "calibration", "parameterVersion")}
        write_json(replay / "input.json", dict(public, version=1, **files))
        write_json(bundle / "qa.json", dict(meta, version=1, sourceSha256=sha256(args.source),
                                            reference=ref, recording=files["recording"]))
        os.rename(bundle, dest)
    return dest


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("conditions", "source", "reference", "recording", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    try:
        print(package(parser.parse_args()))
    except (OSError, ValueError, EOFError, wave.Error) as error:
        parser.exit(1, f"{error}\n")
