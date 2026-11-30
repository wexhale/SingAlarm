"""Offline P00 baseline. Inputs must be time-matched PCM16 WAV clips."""

import argparse
import hashlib
import json
import math
import wave
from pathlib import Path

import numpy as np

from timer import EffectiveTimer


RATE = 8000
FRAME = 320
VERSION = "p00-baseline-1"


def read_audio(path):
    with wave.open(str(path), "rb") as wav:
        if wav.getsampwidth() != 2:
            raise ValueError(f"{path}: expected PCM16 WAV")
        rate = wav.getframerate()
        data = np.frombuffer(wav.readframes(wav.getnframes()), dtype="<i2")
        mono = data.reshape(-1, wav.getnchannels()).mean(axis=1) / 32768
    if rate < RATE or len(mono) < rate // 2:
        raise ValueError(f"{path}: need at least 0.5 seconds at 8 kHz or higher")
    if rate == RATE:
        return mono
    # Filter above the target Nyquist frequency before decimation.
    spectrum = np.fft.rfft(mono)
    spectrum[np.fft.rfftfreq(len(mono), 1 / rate) >= RATE / 2] = 0
    filtered = np.fft.irfft(spectrum, n=len(mono))
    return np.interp(np.arange(len(mono) * RATE // rate) * rate / RATE,
                     np.arange(len(mono)), filtered)


def pitch(frame):
    centered = frame - frame.mean()
    energy = float(centered @ centered)
    if energy < 1e-8:
        return None, 0.0
    corr = np.correlate(centered, centered, "full")[len(frame)-1:] / energy
    peaks = [lag for lag in range(9, 102)
             if corr[lag-1] < corr[lag] >= corr[lag+1]]
    if not peaks:
        return None, 0.0
    best = max(corr[k] for k in peaks)
    lag = next(k for k in peaks if corr[k] >= best * .95) if best > 0 else peaks[0]
    confidence = float(max(0, corr[lag]))
    return (RATE / lag if confidence >= .55 else None), confidence


def locate(signal, probe):
    n = len(probe)
    if len(signal) < n or np.linalg.norm(probe) < 1e-6:
        raise ValueError("insufficient audio for alignment")
    size = 1 << (len(signal) + n - 2).bit_length()
    conv = np.fft.irfft(np.fft.rfft(signal, size) * np.fft.rfft(probe[::-1], size), size)
    energy = np.r_[0, np.cumsum(signal**2)]
    norm = np.sqrt(np.maximum(energy[n:] - energy[:-n], 1e-12)) * np.linalg.norm(probe)
    scores = abs(conv[n-1:len(signal)]) / norm
    index = int(np.argmax(scores))
    if scores[index] < .30:
        raise ValueError("weak playback alignment")
    return index, float(scores[index])


def template(melody, song):
    frames = []
    for i in range(0, len(melody)-FRAME+1, FRAME):
        hz, confidence = pitch(melody[i:i+FRAME])
        frames.append(dict(timeMs=i//8, hz=hz, confidence=confidence, voiced=hz is not None))
    if not any(f["voiced"] for f in frames):
        raise ValueError("no usable pitch in template")
    return dict(version=VERSION, song=song, durationMs=len(melody)/8,
                frameMs=FRAME//8, frames=frames)


def replay(reference, recording, model, floor):
    if len(recording) < len(reference):
        raise ValueError("incomplete recording")
    probe = min(RATE, len(reference)//3)
    preroll = len(recording) - len(reference)
    offset, head = locate(recording[:preroll+probe], reference[:probe])
    tail_offset, tail = locate(recording[len(reference)-probe:], reference[-probe:])
    drift = tail_offset - offset
    if abs(drift) > 8:
        raise ValueError(f"alignment drift exceeds debug limit: {drift/8} ms")
    aligned = recording[offset:offset+len(reference)]
    gain = float(np.dot(aligned, reference) / np.dot(reference, reference))
    residual = aligned - reference * gain
    trace = []
    timer = EffectiveTimer()
    for target in model["frames"]:
        start = target["timeMs"] * 8
        frame = residual[start:start+FRAME]
        hz, confidence = pitch(frame)
        rms = math.sqrt(float(frame @ frame) / FRAME)
        db = 20 * math.log10(rms) if rms else None
        match = hz is not None and target["voiced"] and .9 <= hz / target["hz"] <= 1.1
        valid = match and db is not None and db >= floor
        time = (start + offset)//8
        added = timer.update(time, time+FRAME//8, valid)
        trace.append(dict(recordingMs=time, clipMs=start//8, hz=hz, voiced=hz is not None,
                          confidence=confidence, dbfs=db, pitchMatch=match,
                          valid=valid, addedMs=added, totalMs=timer.total_ms))
    return dict(offsetMs=offset/8, driftMs=drift/8, alignmentConfidence=[head, tail],
                echoGain=gain, trace=trace, unlockedAtMs=timer.unlocked_at_ms)


def verify_bundle(reference, recording, trial_id, hashes):
    parents = {path.parent.resolve() for path in (reference, recording)}
    if not any((p / "input.json").exists() or
               (p.name == "replay" and (p.parent / "qa.json").exists()) for p in parents):
        return
    if len(parents) != 1:
        raise ValueError("bundle audio must share one directory")
    manifest = json.loads((parents.pop() / "input.json").read_text(encoding="utf-8"))
    if not isinstance(manifest, dict):
        raise ValueError("invalid input.json")
    version = manifest.get("version")
    if type(version) is not int or version != 1:
        raise ValueError(f"unsupported input.json version: {version!r}")
    if manifest.get("trialId") != trial_id:
        raise ValueError("input.json trialId mismatch")
    for role, path in (("reference", reference), ("recording", recording)):
        entry = manifest.get(role)
        if not isinstance(entry, dict) or entry.get("file") != path.name:
            raise ValueError(f"input.json {role} filename mismatch")
        if entry.get("sha256") != hashes[str(path)]:
            raise ValueError(f"input.json {role} sha256 mismatch")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("recording", type=Path)
    parser.add_argument("--vocal-stem", type=Path)
    parser.add_argument("--trial-id", required=True)
    parser.add_argument("--min-dbfs", required=True, type=float)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result = dict(version=VERSION, trialId=args.trial_id, minDbfs=args.min_dbfs)
    if not -120 <= args.min_dbfs <= 0:
        parser.error("expected a calibrated dBFS threshold between -120 and 0")
    try:
        result["sha256"] = {str(p): hashlib.sha256(p.read_bytes()).hexdigest()
                            for p in (args.reference, args.recording, args.vocal_stem) if p}
        verify_bundle(args.reference, args.recording, args.trial_id, result["sha256"])
        ref = read_audio(args.reference)
        stem = read_audio(args.vocal_stem) if args.vocal_stem else ref
        if len(stem) != len(ref):
            raise ValueError("stem duration differs from reference")
        model = template(stem, args.reference.stem)
        result.update(template=model, **replay(ref, read_audio(args.recording), model,
                                              args.min_dbfs))
        result["status"] = "complete"
    except (ValueError, OSError, wave.Error, EOFError) as error:
        result.update(status="failed", error=str(error))
    with args.output.open("x") as output:
        json.dump(result, output, allow_nan=False)
    if result["status"] == "failed":
        parser.exit(1, result["error"] + "\n")


if __name__ == "__main__":
    main()
