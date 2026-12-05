"""Offline P00 baseline. Inputs must be time-matched PCM16 WAV clips."""

import argparse
from bisect import bisect_right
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


CANDIDATE = "app-007-candidate-1"
SLICE = 160
LAG_MS = 120


def phrases(model):
    """Split template frames on rests, stable pitch changes and two-second limits."""
    result = []
    notes = []
    for frame in model["frames"]:
        start = frame["timeMs"]
        hz = frame["hz"]
        if notes and (not hz or start >= notes[0][0] + 2000 or start != notes[-1][1]):
            result.append(notes)
            notes = []
        if hz:
            end = start + model["frameMs"]
            if notes and abs(1200 * math.log2(hz / notes[-1][2])) <= 50:
                notes[-1][1] = end
            else:
                notes.append([start, end, hz])
    if notes:
        result.append(notes)
    return result


def score_phrase(notes, matches, difficulty):
    cents = [1200 * math.log2(float(np.median(hzs)) / note[2])
             for note, hzs in zip(notes, matches) if hzs]
    def hits(offset):
        return sum(abs(c - offset) <= 50 + 1e-9 for c in cents)
    original, lower, upper = map(hits, (0, -1200, 1200))
    if difficulty <= 60:
        return max(original, lower, upper) >= math.ceil(len(notes) * difficulty / 60)
    return (original + max(lower, upper) == len(notes) and
            original >= math.ceil(len(notes) * (difficulty - 60) / 40))


def fundamental(samples):
    # Interpolate upward crossings. Require a repeatable period within the slice.
    indices = np.flatnonzero((samples[:-1] <= 0) & (samples[1:] > 0))
    if len(indices) < 2:
        return None
    crossings = indices - samples[indices] / (samples[indices+1] - samples[indices])
    periods = np.diff(crossings)
    period = np.median(periods)
    hz = 16000 / period
    return float(hz) if 65 <= hz <= 1600 and np.max(abs(periods-period)) < .18*period else None


def dbfs(power):
    return 10 * math.log10(power) if power > 0 else None


def slices(mic, start, stop, chunk_size):
    pending = np.empty(0)
    cursor = start
    for pos in range(start, stop, chunk_size):
        data = np.concatenate((pending, mic[pos:min(pos+chunk_size, stop)]))
        used = len(data) // SLICE * SLICE
        for frame in data[:used].reshape(-1, SLICE):
            yield cursor, frame
            cursor += SLICE
        pending = data[used:]


def replay_v2(reference, recording, model, settings, anchors, chunk_size=1024):
    volume = settings["singVolumeV2"]
    difficulty = settings["singPitchV2"]
    if any(type(v) is not int or not 0 <= v <= 100 for v in (volume, difficulty)):
        raise ValueError("invalid V2 settings")
    cap = settings.get("durationMs", 10000) * 16
    if cap <= 0 or chunk_size <= 0:
        raise ValueError("invalid duration or chunk size")
    ref = np.interp(np.arange(len(reference)*2)/2, np.arange(len(reference)), reference)
    trace, decisions = [], []
    total = 0
    segments = []
    for anchor in anchors:
        if segments:
            prior = segments[-1]
            delta = anchor["fileSample"] - prior["fileSample"]
            if (anchor["generation"] == prior["generation"] and
                    anchor["firstSample"] == prior["firstSample"] + delta and
                    abs(anchor["clipMs"] - prior["clipMs"] - delta/16) < .001 and
                    not prior.get("naturalEnd") and delta > 0):
                prior["naturalEnd"] = anchor.get("naturalEnd", False)
                continue
        segments.append(dict(anchor))
    anchors = segments
    last_generation = -1
    for i, anchor in enumerate(anchors):
        start = anchor["fileSample"]
        stop = anchors[i+1]["fileSample"] if i+1 < len(anchors) else len(recording)
        if not 0 <= start < stop <= len(recording):
            raise ValueError("invalid PCM anchor extent")
        generation = anchor["generation"]
        if generation < last_generation:
            continue
        last_generation = generation
        offset, gain, missed = 0, None, 0
        powers, rows = [], []
        pitch_history = np.empty(0)
        for pos, frame in slices(recording, start, stop, chunk_size):
            initial = round(anchor["clipMs"]*16) + pos-start
            left, right = max(0, initial-1600), min(len(ref), initial+1600+SLICE)
            search = ref[left:right]
            if len(search) >= SLICE:
                try:
                    at, confidence = locate(search, frame)
                except ValueError:
                    confidence = 0
                if confidence >= .85:
                    path = search[at:at+SLICE]
                    gain = float(frame @ path / (path @ path))
                    offset = left+at-initial
                    missed = 0
                else:
                    missed += 1
            else:
                missed += 1
            loc = initial+offset
            trusted = gain is not None and missed <= 50 and 0 <= loc <= len(ref)-SLICE
            predicted = ref[loc:loc+SLICE]*gain if trusted else np.zeros(SLICE)
            residual = frame-predicted
            powers.append(float(np.mean(predicted**2)))
            level = dbfs(sum(powers[-10:])/min(len(powers), 10))
            db = dbfs(float(np.mean(residual**2)))
            valid = bool(trusted and db is not None and
                         db > max(level if level is not None else -math.inf, -60)+1+.11*volume)
            sample = anchor["firstSample"]+pos-start
            hz = None
            if valid and difficulty:
                pitch_history = np.concatenate((pitch_history, residual))[-640:]
                hz = fundamental(residual)
                if hz is None:
                    hz = fundamental(pitch_history)
            else:
                pitch_history = np.empty(0)
            rows.append(dict(generation=generation, firstSample=sample, endSample=sample+SLICE,
                             clipMs=loc/16, offsetMs=offset/16 if trusted else None,
                             residualDbfs=db if trusted else None, playbackDbfs=level if trusted else None,
                             valid=valid, hz=hz,
                             intervals=[]))
        if difficulty and rows:
            settle(rows, model, difficulty, anchor.get("naturalEnd", False), decisions)
        for row in rows:
            if not difficulty and row["valid"]:
                row["intervals"].append([row["firstSample"], row["endSample"]])
            credited = []
            for a,b in row["intervals"]:
                end = min(b, a+cap-total)
                if end > a:
                    credited.append([a,end])
                    total += end-a
            row.update(intervals=credited, totalSamples=total, totalMs=total/16)
        trace.extend(rows)
    return dict(parameterVersion=CANDIDATE, settings=settings, trace=trace,
                phrases=decisions, totalSamples=total, reached=total >= cap)


def settle(rows, model, difficulty, natural_end, decisions):
    groups = phrases(model)
    targets = [(p, n, note) for p, group in enumerate(groups) for n, note in enumerate(group)]
    starts = [note[0] for _, _, note in targets]
    matches = [[[] for _ in group] for group in groups]
    intervals = [[] for _ in groups]
    delays = [0 for _ in groups]
    previous = None
    owner = None
    last = -1
    for row in rows:
        hz = row["hz"]
        t = row["clipMs"]
        if hz is None:
            previous = None
        else:
            onset = previous is None or abs(1200 * math.log2(hz/previous)) > 75
            i = bisect_right(starts, t) - 1
            if onset:
                owner = None
                previous = hz
            if i > last and t-starts[i] <= LAG_MS:
                cents = abs(1200 * math.log2(hz/targets[i][2][2]))
                if onset or min(cents, abs(cents-1200)) <= 50 + 1e-9:
                    previous = hz
                    last = i
                    p,n,_ = targets[last]
                    owner = matches[p][n]
                    if n == len(groups[p])-1:
                        delays[p] = t-starts[i]
        if hz is not None and owner is not None and t < targets[last][2][1]+LAG_MS:
            owner.append(hz)
        if row["valid"]:
            for p, group in enumerate(groups):
                begin = group[0][0]
                if begin >= t+10:
                    break
                end = group[-1][1]+delays[p]
                if p+1 < len(groups):
                    end = min(end, groups[p+1][0][0])
                a = max(0, round((begin-t)*16))
                b = min(SLICE, round((end-t)*16))
                if a < b:
                    intervals[p].append([row["firstSample"]+a, row["firstSample"]+b])
    for group, pairs, pending in zip(groups, matches, intervals):
        begin, end = group[0][0], group[-1][1]
        if rows[0]["clipMs"] > begin or rows[-1]["clipMs"]+10 < end:
            continue
        closing = next((r for r in rows if r["clipMs"]+10 >= end+LAG_MS), None)
        if closing is None and natural_end:
            closing = rows[-1]
        if closing is None:
            continue
        passed = score_phrase(group, pairs, difficulty)
        decisions.append(dict(startMs=begin, endMs=end, passed=passed,
                              generation=closing["generation"], settledAt=closing["endSample"]))
        if passed:
            closing["intervals"].extend(pending)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("recording", type=Path)
    parser.add_argument("--vocal-stem", type=Path)
    parser.add_argument("--trial-id", required=True)
    parser.add_argument("--min-dbfs", type=float)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result = dict(version=VERSION, trialId=args.trial_id, minDbfs=args.min_dbfs)
    manifest_path = args.recording.parent / "input.json"
    if args.min_dbfs is not None and not -120 <= args.min_dbfs <= 0:
        parser.error("expected a calibrated dBFS threshold between -120 and 0")
    try:
        manifest = json.loads(manifest_path.read_text()) if manifest_path.exists() else {}
        if not isinstance(manifest, dict):
            raise ValueError("invalid input.json")
        result["sha256"] = {str(p): hashlib.sha256(p.read_bytes()).hexdigest()
                            for p in (args.reference, args.recording, args.vocal_stem) if p}
        if manifest.get("parameterVersion") == CANDIDATE:
            result = run_candidate(args, manifest, result["sha256"])
        elif manifest.get("parameterVersion", VERSION) != VERSION:
            raise ValueError("unsupported parameterVersion")
        else:
            if args.min_dbfs is None:
                parser.error("--min-dbfs is required for baseline replay")
            verify_bundle(args.reference, args.recording, args.trial_id, result["sha256"])
            result.update(run_baseline(args))
        result["status"] = "complete"
    except (ValueError, KeyError, TypeError, OSError, wave.Error, EOFError) as error:
        result.update(status="failed", error=str(error))
    with args.output.open("x") as output:
        json.dump(result, output, allow_nan=False)
    if result["status"] == "failed":
        parser.exit(1, result["error"] + "\n")


def run_candidate(args, manifest, hashes):
    if manifest["version"] != 2 or manifest["trialId"] != args.trial_id:
        raise ValueError("invalid candidate trial identity")
    signals = []
    for role, path, rate in (("reference", args.reference, RATE), ("recording", args.recording, 16000)):
        entry = manifest[role]
        if entry["file"] != path.name or entry["sha256"] != hashes[str(path)]:
            raise ValueError(f"{role} input mismatch")
        with wave.open(str(path), "rb") as wav:
            if (wav.getsampwidth(), wav.getnchannels(), wav.getframerate()) != (2,1,rate):
                raise ValueError(f"expected mono PCM16 at {rate} Hz")
            signals.append(np.frombuffer(wav.readframes(wav.getnframes()), "<i2") / 32768)
    return dict(trialId=args.trial_id, sha256=hashes, **replay_v2(
        *signals, manifest["template"], manifest["settings"], manifest["anchors"]))


def run_baseline(args):
    ref = read_audio(args.reference)
    stem = read_audio(args.vocal_stem) if args.vocal_stem else ref
    if len(stem) != len(ref):
        raise ValueError("stem duration differs from reference")
    model = template(stem, args.reference.stem)
    return dict(template=model, **replay(ref, read_audio(args.recording), model, args.min_dbfs))


if __name__ == "__main__":
    main()
