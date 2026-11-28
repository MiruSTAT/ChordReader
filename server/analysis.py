"""
Chord Reader - audio analysis pipeline.

Steps (and why):
  1. ffmpeg      -> turn any video/audio into plain WAV (models only read raw audio)
  2. Demucs      -> (optional "vocal removal" mode) keep only bass + other instruments,
                    because vocals and drums add "fake notes" that confuse the chord model
  3. Beat This!  -> exact beat + bar (downbeat) times, so chords line up with the music grid
  4. lv-chordia  -> deep-learning chord model (large vocabulary: maj, min, 7, sus, dim, ...)
  5. Snap        -> give each beat the chord that covers most of it (clean, readable grid)
  6. Key         -> pick the key whose scale chords cover the most song time
"""
import os
import subprocess
import tempfile
from collections import Counter, defaultdict

import numpy as np
import soundfile as sf

NOTE_SHARP = ["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"]
NOTE_FLAT = ["C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B"]
NOTE_PC = {n: i for i, n in enumerate(NOTE_SHARP)}
NOTE_PC.update({n: i for i, n in enumerate(NOTE_FLAT)})
NOTE_PC.update({"Cb": 11, "Fb": 4, "E#": 5, "B#": 0})

# interval names used by lv-chordia for the bass note after "/"
INTERVAL_PC = {"1": 0, "b2": 1, "2": 2, "#2": 3, "b3": 3, "3": 4, "4": 5, "#4": 6, "b5": 6,
               "5": 7, "#5": 8, "b6": 8, "6": 9, "bb7": 9, "b7": 10, "7": 11,
               "b9": 1, "9": 2, "#9": 3, "11": 5, "#11": 6, "b13": 8, "13": 9}

# lv-chordia quality -> how musicians write it
QUALITY_SUFFIX = {
    "maj": "", "min": "m", "7": "7", "maj7": "maj7", "min7": "m7", "dim": "dim",
    "aug": "aug", "sus4": "sus4", "sus2": "sus2", "hdim7": "m7b5", "dim7": "dim7",
    "maj6": "6", "min6": "m6", "9": "9", "maj9": "maj9", "min9": "m9", "11": "11",
    "min11": "m11", "13": "13", "maj13": "maj13", "min13": "m13", "minmaj7": "m(maj7)",
    "7sus4": "7sus4", "add9": "add9", "madd9": "madd9", "1": "5", "5": "5",
}

FLAT_MAJOR_KEYS = {5, 10, 3, 8, 1, 6}   # F Bb Eb Ab Db Gb
FLAT_MINOR_KEYS = {2, 7, 0, 5, 10, 3}   # Dm Gm Cm Fm Bbm Ebm

_demucs_model = None
_beat_model = None


# ---------------------------------------------------------------- 1. audio
def to_wav(src, dst, sr, channels):
    """Decode any media file to WAV with ffmpeg."""
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", src, "-vn",
                    "-ac", str(channels), "-ar", str(sr), dst], check=True)


# ---------------------------------------------------------------- 2. demucs
def _demucs(wav44_stereo):
    """Run Demucs. Returns (stems tensor, source names, sample rate)."""
    global _demucs_model
    import torch
    from demucs.apply import apply_model
    if _demucs_model is None:
        if os.environ.get("CR_FAKE_DEMUCS"):            # test mode (no weights download)
            from demucs.htdemucs import HTDemucs
            _demucs_model = HTDemucs(sources=["drums", "bass", "other", "vocals"])
        else:
            from demucs.pretrained import get_model
            _demucs_model = get_model("htdemucs")
        _demucs_model.eval()
    model = _demucs_model
    torch.set_num_threads(max(1, os.cpu_count() or 1))

    wav, sr = sf.read(wav44_stereo, always_2d=True, dtype="float32")
    x = torch.from_numpy(wav.T.copy())                  # (channels, samples)
    ref = x.mean(0)
    mean, std = ref.mean(), ref.std() + 1e-8
    x = (x - mean) / std                                # Demucs expects normalised audio
    with torch.no_grad():
        out = apply_model(model, x[None], device="cpu", shifts=0, split=True,
                          overlap=0.25, progress=False, num_workers=0)[0]
    out = out * std + mean
    return out, list(model.sources), sr


def separate_harmony(wav44_stereo, out_path, progress=None):
    """Keep bass + other (piano, guitar, keys...). Drop vocals and drums."""
    out, src, sr = _demucs(wav44_stereo)
    harm = out[src.index("bass")] + out[src.index("other")]
    sf.write(out_path, harm.numpy().T, sr)
    return out_path


def separate_vocals(wav44_stereo, out_path):
    """Keep only the voice (for lyrics). Saved as 16 kHz mono = what Whisper reads."""
    import librosa
    out, src, sr = _demucs(wav44_stereo)
    voc = out[src.index("vocals")].mean(0).numpy()
    voc = librosa.resample(voc, orig_sr=sr, target_sr=16000)
    sf.write(out_path, voc, 16000)
    return out_path


# ---------------------------------------------------------------- 3. beats
def track_beats(wav_path, duration):
    """Returns (beat_times, downbeat_times). Falls back to librosa if needed."""
    global _beat_model
    try:
        from beat_this.inference import File2Beats
        if _beat_model is None:
            ckpt = os.environ.get("CR_BEAT_CKPT", "final0")
            _beat_model = File2Beats(checkpoint_path=ckpt, device="cpu", dbn=False)
        beats, downbeats = _beat_model(wav_path)
        beats = np.asarray(beats, dtype=float)
        downbeats = np.asarray(downbeats, dtype=float)
        gap = float(np.median(np.diff(beats))) if len(beats) >= 8 else 0.0
        if 0.24 <= gap <= 1.5:                          # sanity: 40-250 BPM
            return beats, downbeats, "beat_this"
        print("beat_this result rejected, median gap", gap)
    except Exception as e:                               # keep going with librosa
        print("beat_this failed:", e)
    import librosa
    y, sr = librosa.load(wav_path, sr=22050, mono=True)
    _, beats = librosa.beat.beat_track(y=y, sr=sr, units="time")
    beats = np.asarray(beats, dtype=float)
    if len(beats) < 2:                                   # silence / no rhythm: 120 bpm grid
        beats = np.arange(0, duration, 0.5)
    return beats, beats[::4], "librosa"


def complete_beats(beats, duration):
    """Make the beat grid cover the WHOLE song.

    Why: each beat gets one chord. Beat trackers often stop early in fades/quiet
    outros (or skip a quiet bridge), so the last beat would stretch to the end
    of the song and every chord change after it was lost. We fill gaps at the
    song's normal beat spacing and carry the beats on to the start/end.
    """
    beats = np.unique(np.asarray(beats, dtype=float))
    beats = beats[(beats >= 0) & (beats < duration)]
    if len(beats) < 2:
        return beats
    gap = float(np.median(np.diff(beats)))
    if gap <= 0:
        return beats
    out = []
    t = beats[0] - gap                                   # intro before the first beat
    while t > 0.05:
        out.append(t)
        t -= gap
    out = out[::-1]
    for a, b in zip(beats[:-1], beats[1:]):              # holes in the middle
        out.append(a)
        n = int(round((b - a) / gap)) - 1
        if (b - a) > 1.5 * gap and n > 0:
            out.extend(a + (b - a) * k / (n + 1) for k in range(1, n + 1))
    out.append(beats[-1])
    t = beats[-1] + gap                                  # outro after the last beat
    while t < duration - 0.25 * gap:
        out.append(t)
        t += gap
    return np.asarray(out, dtype=float)


def complete_bar_starts(starts, n_beats, per_bar):
    """Continue the bar lines (every per_bar beats) through added/filled beats."""
    starts = sorted(set(int(s) for s in starts if 0 <= s < n_beats))
    if not starts:
        return list(range(0, n_beats, per_bar))
    out = list(range(starts[0] % per_bar, starts[0], per_bar))
    for a, b in zip(starts, starts[1:] + [n_beats]):
        out.append(a)
        if b - a > per_bar + per_bar // 2:               # long gap = filled beats
            out.extend(range(a + per_bar, b - per_bar // 2, per_bar))
    return sorted(set(out))


# ---------------------------------------------------------------- 4. chords
def louder_quiet_parts(src, dst):
    """Copy of the audio where soft passages are turned up (for the chord model only).

    Why: lv-chordia hears quiet intros/verses/outros as "no chord". dynaudnorm raises
    quiet parts towards the loud ones, but the gain is capped (m=8 -> max ~18 dB) so
    room noise and true silence are NOT blown up into fake chords.
    Beats still use the original audio (their timing doesn't need it).
    """
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", src,
                    "-af", "dynaudnorm=f=300:g=15:p=0.9:m=8", dst], check=True)
    return dst


def silent_beats(wav_path, beats, duration, floor_db=-45.0):
    """True for beats that are really silent: louder than nothing, quieter than floor_db
    below the song's loud parts (95th percentile). These stay "N" (no chord)."""
    y, sr = sf.read(wav_path, dtype="float32", always_2d=True)
    y = y.mean(1)
    edges = list(beats) + [max(duration, beats[-1] + 0.5)]
    rms = np.zeros(len(beats))
    for i in range(len(beats)):
        a, b = int(edges[i] * sr), int(edges[i + 1] * sr)
        seg = y[a:max(b, a + 1)]
        rms[i] = float(np.sqrt(np.mean(seg ** 2))) if len(seg) else 0.0
    loud = float(np.percentile(rms, 95)) if len(rms) else 0.0
    if loud <= 0:
        return np.ones(len(beats), dtype=bool)
    return 20 * np.log10(np.maximum(rms, 1e-9) / loud) < floor_db


def recognise_chords(wav_path):
    from lv_chordia.chord_recognition import chord_recognition
    return chord_recognition(os.path.abspath(wav_path))


# ---------------------------------------------------------------- labels
def parse_label(label):
    """'Eb:min7/b3' -> (root_pc, quality, bass_pc or None). 'N' -> None."""
    if not label or label in ("N", "X"):
        return None
    root, _, rest = label.partition(":")
    quality, _, bass = (rest or "maj").partition("/")
    if root not in NOTE_PC:
        return None
    rpc = NOTE_PC[root]
    bpc = (rpc + INTERVAL_PC[bass]) % 12 if bass in INTERVAL_PC else None
    if bpc == rpc:
        bpc = None
    return rpc, quality or "maj", bpc


def is_minorish(quality):
    return quality.startswith("min") or quality.startswith("hdim") or quality.startswith("dim")


def spell(pc, flats):
    return (NOTE_FLAT if flats else NOTE_SHARP)[pc % 12]


def display(parsed, flats):
    if parsed is None:
        return "N"
    rpc, q, bpc = parsed
    s = spell(rpc, flats) + QUALITY_SUFFIX.get(q, q)
    if bpc is not None:
        s += "/" + spell(bpc, flats)
    return s


# ---------------------------------------------------------------- 6. key
def estimate_key(segments):
    """Score all 24 keys: time covered by chords that belong to that key."""
    dur = defaultdict(float)
    for s in segments:
        p = parse_label(s["chord"])
        if p:
            dur[(p[0], is_minorish(p[1]))] += s["end_time"] - s["start_time"]
    best, best_score = (0, False), -1.0
    major_steps = [(0, False, 2.0), (2, True, 1), (4, True, 1), (5, False, 1.2),
                   (7, False, 1.5), (9, True, 1), (11, True, 0.5)]
    for tonic in range(12):
        for minor in (False, True):
            rel = (tonic + 3) % 12 if minor else tonic   # minor key = its relative major's chords
            score = 0.0
            for step, chord_minor, w in major_steps:
                pc = (rel + step) % 12
                weight = w
                if minor and step == 9:                   # vi of relative major = tonic of minor
                    weight = 2.0
                elif minor and step == 0:
                    weight = 1.0
                score += weight * dur.get((pc, chord_minor), 0.0)
            if minor:                                      # harmonic minor V chord (e.g. E in Am)
                score += 1.0 * dur.get(((tonic + 7) % 12, False), 0.0)
            if score > best_score:
                best, best_score = (tonic, minor), score
    tonic, minor = best
    flats = tonic in (FLAT_MINOR_KEYS if minor else FLAT_MAJOR_KEYS)
    name = spell(tonic, flats) + ("m" if minor else "")
    return name, flats


# ---------------------------------------------------------------- 5. snap
def snap_to_beats(segments, beats, duration):
    """For every beat interval pick the chord with the largest overlap."""
    edges = list(beats) + [max(duration, beats[-1] + 0.5)]
    out = []
    j = 0
    for i in range(len(beats)):
        a, b = edges[i], edges[i + 1]
        cover = Counter()
        while j < len(segments) and segments[j]["end_time"] <= a:
            j += 1
        k = j
        while k < len(segments) and segments[k]["start_time"] < b:
            s = segments[k]
            ov = min(b, s["end_time"]) - max(a, s["start_time"])
            if ov > 0:
                cover[s["chord"]] += ov
            k += 1
        out.append(cover.most_common(1)[0][0] if cover else "N")
    return out


# ---------------------------------------------------------------- main
def analyse(media_path, mode="standard", progress=lambda p, m: None, quiet=True):
    work = tempfile.mkdtemp(prefix="cr_")
    mono = os.path.join(work, "mono.wav")
    progress(3, "Preparing audio")
    to_wav(media_path, mono, 22050, 1)
    duration = sf.info(mono).duration

    chord_src = mono
    used_mode = "standard"
    if mode == "vocal_removal":
        try:
            progress(8, "Removing vocals and drums (slowest step)")
            st = os.path.join(work, "stereo44.wav")
            to_wav(media_path, st, 44100, 2)
            chord_src = separate_harmony(st, os.path.join(work, "harmony.wav"))
            used_mode = "vocal_removal"
        except Exception as e:
            print("demucs failed, using full mix:", e)

    progress(50, "Finding the beats")
    beats, downbeats, beat_engine = track_beats(mono, duration)
    tracked = len(beats)
    beats = complete_beats(beats, duration)

    progress(58, "Reading the chords")
    if quiet:                                           # "Hear quiet parts" (Settings)
        try:
            chord_src = louder_quiet_parts(chord_src, os.path.join(work, "levelled.wav"))
        except Exception as e:
            print("dynaudnorm failed, using original level:", e)
    raw = recognise_chords(chord_src)

    progress(92, "Building the chord grid")
    key, flats = estimate_key(raw)
    beat_labels = snap_to_beats(raw, beats, duration)
    beat_chords = [display(parse_label(l), flats) for l in beat_labels]
    if quiet:                                           # real silence stays "no chord"
        try:
            for i, sil in enumerate(silent_beats(mono, beats, duration)):
                if sil:
                    beat_chords[i] = "N"
        except Exception as e:
            print("silence check failed:", e)

    # bar starts = index of the beat closest to each downbeat
    bar_starts = sorted({int(np.argmin(np.abs(beats - d))) for d in downbeats}) if len(downbeats) else []
    if beat_engine != "beat_this" or len(bar_starts) < 2:
        # No reliable downbeats: chords usually change on beat 1, so choose the
        # bar offset (0-3) where the most chord changes land.
        changes = [i for i in range(1, len(beat_chords)) if beat_chords[i] != beat_chords[i - 1]]
        offset = max(range(4), key=lambda o: sum(1 for i in changes if i % 4 == o))
        bar_starts = list(range(offset, len(beats), 4))
        if offset:
            bar_starts = [0] + bar_starts
    gaps = np.diff(bar_starts)
    beats_per_bar = int(np.median(gaps)) if len(gaps) else 4
    if beats_per_bar not in (2, 3, 4, 6):
        beats_per_bar = 4
    bar_starts = complete_bar_starts(bar_starts, len(beats), beats_per_bar)

    bpm = float(60.0 / np.median(np.diff(beats))) if len(beats) > 1 else 0.0

    segments = []
    for i, c in enumerate(beat_chords):
        if segments and segments[-1]["chord"] == c:
            continue
        segments.append({"start": round(float(beats[i]), 3), "chord": c})
    for i, s in enumerate(segments):
        s["end"] = segments[i + 1]["start"] if i + 1 < len(segments) else round(duration, 3)

    progress(100, "Done")
    return {
        "version": 3,
        "quiet_parts": bool(quiet),
        "duration": round(duration, 3),
        "key": key,
        "bpm": round(bpm, 1),
        "beats_per_bar": beats_per_bar,
        "beats": [round(float(b), 3) for b in beats],
        "bar_starts": [int(b) for b in bar_starts],
        "beat_chords": beat_chords,
        "segments": segments,
        "mode": used_mode,
        "beat_engine": beat_engine,
        "beats_tracked": tracked,                       # before filling (for checking)
        "beats_added": len(beats) - tracked,
        "raw": [{"start": round(r["start_time"], 3), "end": round(r["end_time"], 3),
                 "chord": display(parse_label(r["chord"]), flats)} for r in raw],
    }
