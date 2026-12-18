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


CANDIDATE = "app-021-candidate-1"
SLICE = 160
WIN = 640
ACQ_WIN_8K = 4000
SEARCH_MIN_8K = -4800
SEARCH_MAX_8K = 1200
FFT_N = 16384
GCC_BIN_LO = 512
GCC_BIN_HI = 7168
GCC_SIGMA_MIN = 8.0
TAPS = 32
PRE_TAPS = 4
NLMS_MU = 0.25
NLMS_EPS = 1e-4
WEIGHT_MAX_NORM_SQ = 16.0
ENV_SLICES = 10
CAL_MIN_SLICES = 40
CAL_MAX_SLICES = 200
NOISE_FLOOR_DBFS = -52.0
PRE_MARGIN_MS = 80.0
POST_MARGIN_MS = 150.0
MAX_PHRASE_MS = 1500
SLIDING_WIN = 32
SLIDING_MIN_VALID = 16


def _biquad_hpf(fc, fs):
    k = math.tan(math.pi * fc / fs)
    norm = 1.0 / (1.0 + math.sqrt(2.0) * k + k * k)
    return (norm, -2.0 * norm, norm, 2.0 * (k * k - 1.0) * norm,
            (1.0 - math.sqrt(2.0) * k + k * k) * norm)


def _biquad_lpf(fc, fs):
    k = math.tan(math.pi * fc / fs)
    norm = 1.0 / (1.0 + math.sqrt(2.0) * k + k * k)
    b0 = k * k * norm
    return (b0, 2.0 * b0, b0, 2.0 * (k * k - 1.0) * norm,
            (1.0 - math.sqrt(2.0) * k + k * k) * norm)


_HPF_COEFF = _biquad_hpf(80.0, 16000.0)
_LPF_COEFF = _biquad_lpf(1800.0, 16000.0)
_LP600_COEFF = _biquad_lpf(600.0, 16000.0)


def _split_band_slice(samples, state):
    b0, b1, b2, a1, a2 = _LP600_COEFF
    x1, x2, y1, y2 = state
    lo_sum = 0.0
    hi_sum = 0.0
    for i in range(len(samples)):
        x0 = float(samples[i])
        y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        h0 = x0 - y0
        lo_sum += y0 * y0
        hi_sum += h0 * h0
        x2, x1 = x1, x0
        y2, y1 = y1, y0
    return lo_sum / len(samples), hi_sum / len(samples), (x1, x2, y1, y2)


def _apply_biquad(samples, coeff):
    b0, b1, b2, a1, a2 = coeff
    x1 = x2 = y1 = y2 = 0.0
    out = np.empty(len(samples), dtype=np.float64)
    for i in range(len(samples)):
        x0 = float(samples[i])
        y0 = b0 * x0 + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        out[i] = y0
        x2, x1 = x1, x0
        y2, y1 = y1, y0
    return out


def folded_cents(hz, target_hz):
    cents = 1200.0 * math.log2(hz / target_hz)
    m = ((cents % 1200.0) + 1200.0) % 1200.0
    return min(m, 1200.0 - m)


def tol_cents(difficulty):
    if difficulty <= 30:
        return 150.0 - 30.0 * (difficulty - 1) / 29.0
    if difficulty <= 60:
        return 120.0 - 35.0 * (difficulty - 31) / 29.0
    return 85.0 - 35.0 * (difficulty - 61) / 39.0


def phrases(model):
    """Split template frames on rests, stable pitch changes and 1.5-second limits."""
    result = []
    notes = []
    for frame in model["frames"]:
        start = frame["timeMs"]
        hz = frame["hz"]
        if notes and (not hz or start >= notes[0][0] + MAX_PHRASE_MS or start != notes[-1][1]):
            result.append(notes)
            notes = []
        if hz:
            end = start + model["frameMs"]
            if notes and abs(1200.0 * math.log2(hz / notes[-1][2])) <= 50.0:
                notes[-1][1] = end
            else:
                notes.append([start, end, float(hz)])
    if notes:
        result.append(notes)
    return result


def score_phrase(notes, matches, difficulty):
    tol = tol_cents(difficulty) + 1e-9
    cents = [1200.0 * math.log2(float(np.median(hzs)) / note[2])
             for note, hzs in zip(notes, matches) if hzs]
    def hits(offset):
        return sum(abs(c - offset) <= tol for c in cents)
    original, lower, upper = hits(0.0), hits(-1200.0), hits(1200.0)
    n = len(notes)
    best_single = max(original, lower, upper)
    if difficulty <= 60:
        ratio = 0.30 + 0.25 * (difficulty - 31) / 29.0
        return best_single >= math.ceil(n * ratio)
    total_hits = original + max(lower, upper)
    total_ratio = 0.55 + 0.30 * (difficulty - 61) / 39.0
    orig_ratio = 0.30 + 0.70 * (difficulty - 61) / 39.0
    return (best_single >= math.ceil(n * 0.55) and
            total_hits >= math.ceil(n * total_ratio) and
            original >= math.ceil(total_hits * orig_ratio))


def fundamental(samples):
    """2nd-order Butterworth bandpass (80-1800 Hz, 4th-order LPF) + 8 kHz YIN (65-1600 Hz)."""
    if len(samples) < WIN:
        return None
    bp = _apply_biquad(_apply_biquad(_apply_biquad(samples, _HPF_COEFF), _LPF_COEFF), _LPF_COEFF)
    buf8k = 0.5 * (bp[0::2] + bp[1::2])
    w_len = 160
    tau_min = 5
    tau_max = 123
    d = np.zeros(tau_max + 2, dtype=np.float64)
    cmndf = np.ones(tau_max + 2, dtype=np.float64)
    running = 0.0
    for tau in range(1, tau_max + 2):
        diff = buf8k[:w_len] - buf8k[tau:tau + w_len]
        val = float(diff @ diff)
        d[tau] = val
        running += val
        cmndf[tau] = val * tau / running if running > 1e-12 else 1.0
    best_tau = -1
    for tau in range(tau_min, tau_max + 1):
        if cmndf[tau] < 0.25 and cmndf[tau] <= cmndf[tau - 1] and cmndf[tau] < cmndf[tau + 1]:
            best_tau = tau
            break
    if best_tau < 0:
        cand = tau_min + int(np.argmin(cmndf[tau_min:tau_max + 1]))
        if cmndf[cand] < 0.20:
            best_tau = cand
        else:
            return None
    denom = 2.0 * (cmndf[best_tau - 1] - 2.0 * cmndf[best_tau] + cmndf[best_tau + 1])
    if abs(denom) >= 1e-12:
        delta = max(-0.5, min(0.5, (cmndf[best_tau - 1] - cmndf[best_tau + 1]) / denom))
    else:
        delta = 0.0
    tau_star = best_tau + delta
    hz = 8000.0 / tau_star
    return float(hz) if 65.0 <= hz <= 1600.0 else None


def dbfs(power):
    return 10.0 * math.log10(power) if power > 0.0 else None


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


def _ref16(ref_arr, idx):
    if 0 <= idx < len(ref_arr):
        return float(ref_arr[idx])
    return 0.0


def _gcc_phat_8k(mic8, ref8):
    """Band-limited (250-3500 Hz) GCC-PHAT over [SEARCH_MIN_8K, SEARCH_MAX_8K] at 8 kHz."""
    X = np.fft.rfft(ref8, FFT_N) * np.conj(np.fft.rfft(mic8, FFT_N))
    mag = np.abs(X)
    W = np.zeros_like(X)
    sl = slice(GCC_BIN_LO, GCC_BIN_HI + 1)
    valid = mag[sl] > 1e-12
    W[sl] = np.where(valid, X[sl] / np.where(valid, mag[sl], 1.0), 0.0)
    cc = np.fft.irfft(W, FFT_N)
    valid_len = SEARCH_MAX_8K - SEARCH_MIN_8K + 1
    seg = cc[:valid_len]
    std = float(np.sqrt(np.mean(seg * seg)))
    if std < 1e-12:
        return 0, 0.0
    idx = int(np.argmax(np.abs(seg)))
    return SEARCH_MIN_8K + idx, float(abs(seg[idx]) / std)


def replay_v2(reference, recording, model, settings, anchors, chunk_size=1024):
    volume = settings["singVolumeV2"]
    difficulty = settings["singPitchV2"]
    if any(type(v) is not int or not 0 <= v <= 100 for v in (volume, difficulty)):
        raise ValueError("invalid V2 settings")
    cap = settings.get("durationMs", 10000) * 16
    if cap <= 0 or chunk_size <= 0:
        raise ValueError("invalid duration or chunk size")
    ref = np.interp(np.arange(len(reference)*2)/2, np.arange(len(reference)), reference)
    ref_len = len(ref)
    groups = phrases(model) if difficulty > 0 else []
    notes = [(g, note[0], note[1], note[2]) for g, group in enumerate(groups) for note in group]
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
        offset = 0
        aligned = False
        acq_counter = 0
        mic8_buf = np.zeros(ACQ_WIN_8K, dtype=np.float64)
        mic8_filled = 0
        m_st = (0.0, 0.0, 0.0, 0.0)
        r_st = (0.0, 0.0, 0.0, 0.0)
        m_lo_p, m_hi_p, r_lo_p, r_hi_p = [], [], [], []
        r_lo_dec = 0.0
        r_hi_dec = 0.0
        cal_lo, cal_hi = [], []
        base_lo, base_hi = None, None
        w = np.zeros(TAPS, dtype=np.float64)
        res_win = np.zeros(WIN, dtype=np.float64)
        res_filled = 0
        rows = []
        ring = []
        for pos, frame in slices(recording, start, stop, chunk_size):
            initial = round(anchor["clipMs"] * 16) + pos - start
            f8 = 0.5 * (frame[0::2] + frame[1::2])
            if mic8_filled < ACQ_WIN_8K:
                mic8_buf[mic8_filled:mic8_filled + 80] = f8
                mic8_filled += 80
            else:
                mic8_buf[:-80] = mic8_buf[80:]
                mic8_buf[-80:] = f8

            if not aligned and mic8_filled == ACQ_WIN_8K:
                if acq_counter % 25 == 0:
                    win_start_8 = (initial - (2 * ACQ_WIN_8K - SLICE)) // 2
                    r_lo = win_start_8 + SEARCH_MIN_8K
                    r_hi = win_start_8 + ACQ_WIN_8K + SEARCH_MAX_8K
                    ref8 = np.zeros(r_hi - r_lo, dtype=np.float64)
                    src_lo = max(0, r_lo)
                    src_hi = min(len(reference), r_hi)
                    if src_hi > src_lo:
                        ref8[src_lo - r_lo:src_hi - r_lo] = reference[src_lo:src_hi]
                    off8, sigma = _gcc_phat_8k(mic8_buf, ref8)
                    if sigma >= GCC_SIGMA_MIN:
                        aligned = True
                        offset = off8 * 2
                        w.fill(0.0)
                        m_lo_p.clear(); m_hi_p.clear(); r_lo_p.clear(); r_hi_p.clear()
                        r_lo_dec = 0.0; r_hi_dec = 0.0
                        cal_lo.clear(); cal_hi.clear()
                        base_lo = base_hi = None
                        m_st = r_st = (0.0, 0.0, 0.0, 0.0)
                acq_counter += 1

            at = initial + offset
            in_bounds = 0 <= at <= ref_len - SLICE
            ml, mh, m_st = _split_band_slice(frame, m_st)
            if aligned and in_bounds:
                rl, rh, r_st = _split_band_slice(ref[at:at + SLICE], r_st)
                r_lo_dec = max(rl, r_lo_dec * 0.90)
                r_hi_dec = max(rh, r_hi_dec * 0.90)
                m_lo_p.append(ml); m_hi_p.append(mh); r_lo_p.append(r_lo_dec); r_hi_p.append(r_hi_dec)
                if len(m_lo_p) > ENV_SLICES:
                    m_lo_p.pop(0); m_hi_p.pop(0); r_lo_p.pop(0); r_hi_p.pop(0)
            env_ready = aligned and in_bounds and len(m_lo_p) == ENV_SLICES
            ml_db = dbfs(sum(m_lo_p) / ENV_SLICES) if env_ready else None
            mh_db = dbfs(sum(m_hi_p) / ENV_SLICES) if env_ready else None
            rl_db = dbfs(sum(r_lo_p) / ENV_SLICES) if env_ready else None
            rh_db = dbfs(sum(r_hi_p) / ENV_SLICES) if env_ready else None

            if env_ready:
                if ml_db is not None and rl_db is not None and rl_db > -45.0:
                    rat = ml_db - rl_db
                    if base_lo is None:
                        cal_lo.append(rat)
                        if len(cal_lo) >= CAL_MIN_SLICES:
                            s = sorted(cal_lo)
                            base_lo = s[int(0.90 * (len(s) - 1))]
                    elif rat <= base_lo + 0.5:
                        cal_lo.append(rat)
                        if len(cal_lo) > CAL_MAX_SLICES:
                            cal_lo.pop(0)
                        s = sorted(cal_lo)
                        base_lo = max(base_lo - 0.005, s[int(0.90 * (len(s) - 1))])
                if mh_db is not None and rh_db is not None and rh_db > -45.0:
                    rat = mh_db - rh_db
                    if base_hi is None:
                        cal_hi.append(rat)
                        if len(cal_hi) >= CAL_MIN_SLICES:
                            s = sorted(cal_hi)
                            base_hi = s[int(0.90 * (len(s) - 1))]
                    elif rat <= base_hi + 0.5:
                        cal_hi.append(rat)
                        if len(cal_hi) > CAL_MAX_SLICES:
                            cal_hi.pop(0)
                        s = sorted(cal_hi)
                        base_hi = max(base_hi - 0.005, s[int(0.90 * (len(s) - 1))])

            trusted = bool(env_ready and base_lo is not None and base_hi is not None)
            margin_db = 2.0 + 0.06 * volume
            tot_margin_db = 1.5 + 0.03 * volume
            exp_lo = max(-55.0, (rl_db if rl_db is not None else -55.0) + base_lo) if trusted else -55.0
            exp_hi = max(NOISE_FLOOR_DBFS, (rh_db if rh_db is not None else NOISE_FLOOR_DBFS) + base_hi) if trusted else NOISE_FLOOR_DBFS
            expected_echo_db = 10.0 * math.log10(10.0 ** (exp_lo / 10.0) + 10.0 ** (exp_hi / 10.0)) if trusted else NOISE_FLOOR_DBFS
            mic_env_db = dbfs((sum(m_lo_p) + sum(m_hi_p)) / ENV_SLICES) if env_ready else None
            valid_lo = bool(trusted and ml_db is not None and ml_db > exp_lo + margin_db)
            valid_hi = bool(trusted and mh_db is not None and mh_db > exp_hi + margin_db + 1.5)
            valid = bool((valid_lo or valid_hi) and mic_env_db is not None and mic_env_db > expected_echo_db + tot_margin_db)

            # 32-tap causal NLMS for residual pitch extraction (adapts only on clean playback slices)
            slice_lo_db = dbfs(ml)
            slice_hi_db = dbfs(mh)
            nlms_learn = bool(
                aligned and in_bounds and not valid and
                (not trusted or (
                    (slice_lo_db is None or slice_lo_db <= exp_lo + 0.5) and
                    (slice_hi_db is None or slice_hi_db <= exp_hi + 1.0)
                ))
            )
            residual = np.empty(SLICE, dtype=np.float64)
            if aligned and in_bounds:
                x_vec = np.empty(TAPS, dtype=np.float64)
                for s in range(SLICE):
                    base_idx = at + s + PRE_TAPS
                    x_norm_sq = 0.0
                    pred = 0.0
                    for k in range(TAPS):
                        xv = _ref16(ref, base_idx - k)
                        x_vec[k] = xv
                        x_norm_sq += xv * xv
                        pred += w[k] * xv
                    err = float(frame[s]) - pred
                    residual[s] = err
                    if nlms_learn:
                        step = NLMS_MU * err / (NLMS_EPS + x_norm_sq)
                        sum_sq = 0.0
                        for k in range(TAPS):
                            w[k] += step * x_vec[k]
                            sum_sq += w[k] * w[k]
                        if sum_sq > WEIGHT_MAX_NORM_SQ:
                            w *= 4.0 / math.sqrt(sum_sq)
            else:
                residual[:] = frame

            sample = anchor["firstSample"] + pos - start
            hz = None
            if valid and difficulty > 0:
                if res_filled < WIN:
                    res_win[res_filled:res_filled + SLICE] = residual
                    res_filled += SLICE
                else:
                    res_win[:-SLICE] = res_win[SLICE:]
                    res_win[-SLICE:] = residual
                if res_filled == WIN:
                    hz = fundamental(res_win)
            else:
                res_filled = 0
            clip_ms = at / 16.0
            row_intervals = []
            if difficulty == 0 and valid:
                row_intervals.append([sample, sample + SLICE])
            elif 1 <= difficulty <= 30:
                in_target = False
                pitch_hit = False
                tol = tol_cents(difficulty) + 1e-9
                best_fc = math.inf
                for _, n_start, n_end, n_hz in notes:
                    if n_start - PRE_MARGIN_MS <= clip_ms <= n_end + POST_MARGIN_MS:
                        in_target = True
                        if hz is not None:
                            fc = folded_cents(hz, n_hz)
                            if fc < best_fc:
                                best_fc = fc
                if in_target and best_fc <= tol:
                    pitch_hit = True
                ring.append(dict(firstSample=sample, endSample=sample + SLICE,
                                 validTarget=bool(valid and in_target),
                                 pitchHit=bool(valid and in_target and pitch_hit),
                                 credited=False))
                if len(ring) > SLIDING_WIN:
                    ring.pop(0)
                vt_count = sum(1 for r in ring if r["validTarget"])
                ph_count = sum(1 for r in ring if r["pitchHit"])
                min_ratio = 0.10 + 0.20 * (difficulty - 1) / 29.0
                if vt_count >= SLIDING_MIN_VALID and ph_count >= max(2, math.ceil(vt_count * min_ratio)):
                    for slot in ring:
                        if slot["validTarget"] and not slot["credited"]:
                            slot["credited"] = True
                            row_intervals.append([slot["firstSample"], slot["endSample"]])
            rows.append(dict(generation=generation, firstSample=sample, endSample=sample+SLICE,
                             clipMs=clip_ms, offsetMs=offset/16.0 if trusted else None,
                             residualDbfs=mic_env_db if trusted else None,
                             playbackDbfs=expected_echo_db if trusted else None,
                             valid=valid, hz=hz, intervals=row_intervals))
        if difficulty > 30 and rows:
            settle(rows, model, difficulty, anchor.get("naturalEnd", False), decisions)
        for row in rows:
            before = total
            credited = []
            for a, b in row["intervals"]:
                end = min(b, a + cap - total)
                if end > a:
                    credited.append([a, end])
                    total += end - a
            row.update(intervals=credited, totalSamples=total, totalMs=total/16.0,
                       unlocked=bool(before < cap and total == cap))
        trace.extend(rows)
    return dict(parameterVersion=CANDIDATE, settings=settings, trace=trace,
                phrases=decisions, totalSamples=total, reached=total >= cap)


def settle(rows, model, difficulty, natural_end, decisions):
    groups = phrases(model)
    if not groups:
        return
    targets = [(p, n, note) for p, group in enumerate(groups) for n, note in enumerate(group)]
    matches = [[[] for _ in group] for group in groups]
    intervals = [[] for _ in groups]
    next_group = 0
    first_clip = rows[0]["clipMs"]
    while next_group < len(groups) and groups[next_group][0][0] < first_clip:
        next_group += 1
    for row in rows:
        t = row["clipMs"]
        hz = row["hz"]
        if row["valid"] and hz is not None:
            best_key = None
            best_target = None
            for idx, (p, n, note) in enumerate(targets):
                if p < next_group:
                    continue
                if note[0] - PRE_MARGIN_MS <= t <= note[1] + POST_MARGIN_MS:
                    exact = 0 if note[0] <= t < note[1] else 1
                    fc = folded_cents(hz, note[2])
                    dist = abs(t - 0.5 * (note[0] + note[1]))
                    key = (exact, fc, dist, idx)
                    if best_key is None or key < best_key:
                        best_key = key
                        best_target = (p, n)
            if best_target is not None:
                matches[best_target[0]][best_target[1]].append(hz)
        if row["valid"]:
            for p in range(next_group, len(groups)):
                begin = groups[p][0][0]
                if begin >= t + 10.0:
                    break
                end = groups[p][-1][1] + POST_MARGIN_MS
                if p + 1 < len(groups):
                    end = min(end, groups[p + 1][0][0])
                a = max(0, round((begin - t) * 16.0))
                b = min(SLICE, round((end - t) * 16.0))
                if a < b:
                    intervals[p].append([row["firstSample"] + a, row["firstSample"] + b])
        while next_group < len(groups):
            group = groups[next_group]
            end = group[-1][1]
            if t + 10.0 < end + POST_MARGIN_MS:
                break
            passed = score_phrase(group, matches[next_group], difficulty)
            decisions.append(dict(startMs=group[0][0], endMs=end, passed=passed,
                                  generation=row["generation"], settledAt=row["endSample"]))
            if passed:
                row["intervals"].extend(intervals[next_group])
            next_group += 1
    if natural_end and rows:
        closing = rows[-1]
        t = closing["clipMs"]
        while next_group < len(groups):
            group = groups[next_group]
            end = group[-1][1]
            if t + 10.0 < end:
                break
            passed = score_phrase(group, matches[next_group], difficulty)
            decisions.append(dict(startMs=group[0][0], endMs=end, passed=passed,
                                  generation=closing["generation"], settledAt=closing["endSample"]))
            if passed:
                closing["intervals"].extend(intervals[next_group])
            next_group += 1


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
