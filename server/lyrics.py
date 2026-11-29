"""
Lyrics with timings (like YouTube's auto-subtitles).

  source="auto": 1) LRCLIB (free lyrics database with synced lines) -> exact words
                 2) if the song isn't there: AI (Whisper) listens to the singing
  source="ai":   AI only
  source="db":   lyrics database only (never the AI)

The database match must have a similar TITLE (not only a similar length):
before 2026-11-29 any song of the same length could win, so wrong lyrics came back.

AI = Whisper run on the Demucs VOCALS stem, because music under the voice makes
Whisper hear wrong words or invent lines. Thai + English are detected automatically.
  1) Groq (online, free key from console.groq.com, seconds per song, nothing to download)
  2) else faster-whisper on this PC (only if a model was downloaded with download_lyrics_ai.bat)
Only the separated VOICE is sent to Groq (16 kHz mono mp3, about 1 MB).
Each AI line also gets "words": [{start, end, text}] -> the Songbook puts chords over the exact word.
"""
import json
import os
import re
import tempfile
import time
import unicodedata
from difflib import SequenceMatcher
import urllib.parse
import urllib.request

import analysis

MODELS = ("large-v3", "large-v3-turbo")
GROQ_MODELS = {"large-v3": "whisper-large-v3", "large-v3-turbo": "whisper-large-v3-turbo"}
GROQ_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
CONFIG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "config.json")
UA = "ChordReader/1.0 (https://github.com/MiruSTAT/ChordReader)"   # LRCLIB asks apps to say who they are
_whisper = {}


class LyricsError(Exception):
    pass


# ---------------------------------------------------------------- LRCLIB
JUNK = re.compile(r"\b(official|music video|lyric video|lyrics?|audio|mv|m/v|hd|4k|live|visualizer|"
                  r"video|full version|karaoke)\b", re.I)


def clean_title(title):
    """'PURPEECH - ไม่มีวันไหน [Official MV] | xyz' -> 'PURPEECH - ไม่มีวันไหน'"""
    t = re.split(r"\s[|｜]\s?", title)[0]
    t = re.sub(r"[\(\[【「（][^\)\]】」）]*[\)\]】」）]", " ", t)         # (...) [...] 【...】
    t = JUNK.sub(" ", t)
    t = re.sub(r"\s+(ft|feat)\.?\s.*$", "", t, flags=re.I)
    t = re.sub(r"[\"“”]", "", t)
    return re.sub(r"\s+", " ", t).strip(" -–—_·")


def guesses(title):
    """(artist, track) guesses from a YouTube-style title."""
    t = clean_title(title)
    parts = [p.strip() for p in re.split(r"\s+[-–—]\s+|\s[-–—]|[-–—]\s", t, maxsplit=1) if p.strip()]
    out = []
    if len(parts) == 2:
        out += [(parts[0], parts[1]), (parts[1], parts[0])]
    return t, out


def _get(path, params):
    url = "https://lrclib.net/api/" + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read().decode("utf-8"))


def parse_lrc(text, duration):
    """'[01:02.50] words' lines -> [{start, end, text}]"""
    lines = []
    for raw in text.splitlines():
        stamps = re.findall(r"\[(\d+):(\d+(?:\.\d+)?)\]", raw)
        words = re.sub(r"\[[^\]]*\]", "", raw).strip()
        for mm, ss in stamps:
            lines.append({"start": int(mm) * 60 + float(ss), "text": words})
    lines.sort(key=lambda x: x["start"])
    for i, l in enumerate(lines):
        nxt = lines[i + 1]["start"] if i + 1 < len(lines) else max(duration, l["start"] + 4)
        l["end"] = round(min(nxt, l["start"] + 10), 3)       # don't keep a line lit through a long solo
        l["start"] = round(l["start"], 3)
    return [l for l in lines if l["text"]]


def norm(t):
    """Lower case, no accents/punctuation/spaces -> compares Thai and English the same way."""
    t = unicodedata.normalize("NFKC", t or "").lower()
    return "".join(ch for ch in t if ch.isalnum() or unicodedata.category(ch).startswith("M"))


def title_score(query, parts, track, artist):
    """0..1: how well a database result's name matches the YouTube title."""
    q, tr, ar = norm(query), norm(track), norm(artist)
    if not tr or not q:
        return 0.0
    cands = [norm(p) for p in parts if norm(p)] + [q]
    s = max(SequenceMatcher(None, tr, c).ratio() for c in cands)
    s = max(s, SequenceMatcher(None, ar + tr, q).ratio(), SequenceMatcher(None, tr + ar, q).ratio())
    for c in cands:
        if len(tr) >= 2 and tr in c:
            rest = len(c) - (len(ar) if ar and ar in c else 0)
            s = max(s, min(1.0, len(tr) / max(1, rest)))  # share of the title the name covers
    if ar and len(ar) >= 2 and ar in q:
        s += 0.1                                          # artist also in the title
    return min(s, 1.1)


MIN_SCORE = 0.75


def from_lrclib(title, duration):
    """Best synced match: similar title AND length within 4 s. None if not found."""
    query, pairs = guesses(title)
    parts = [p for pr in pairs for p in pr]
    found = []
    try:
        for artist, track in pairs:
            found += _get("search", {"track_name": track, "artist_name": artist})
        if query:
            found += _get("search", {"q": query})
    except Exception as e:
        print("LRCLIB lookup failed:", e)
    best, best_key = None, None
    for r in found:
        if not r.get("syncedLyrics") or r.get("instrumental"):
            continue
        diff = abs(float(r.get("duration") or 0) - duration) if duration > 0 else 0
        if diff > 4:
            continue
        score = title_score(query, parts, r.get("trackName", ""), r.get("artistName", ""))
        if score < MIN_SCORE:
            continue
        key = (round(score, 2), -diff)
        if best_key is None or key > best_key:
            best, best_key = r, key
    if not best:
        return None
    lines = parse_lrc(best["syncedLyrics"], duration)
    if not lines:
        return None
    return {"source": "lrclib", "language": "", "lines": lines, "score": best_key[0],
            "match": f'{best.get("artistName", "")} - {best.get("trackName", "")}'.strip(" -")}



# ---------------------------------------------------------------- Groq (online Whisper)
def groq_key():
    """Read the key fresh each time, so set_groq_key.bat works without a restart."""
    try:
        with open(CONFIG, encoding="utf-8") as f:
            return (json.load(f).get("groq_key") or "").strip()
    except Exception:
        return ""


def _multipart(fields, file_field, file_name, file_bytes, mime):
    boundary = "----chordreader" + os.urandom(8).hex()
    out = bytearray()
    for k, v in fields:
        out += f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode()
    out += (f'--{boundary}\r\nContent-Disposition: form-data; name="{file_field}"; filename="{file_name}"\r\n'
            f'Content-Type: {mime}\r\n\r\n').encode()
    out += file_bytes + f"\r\n--{boundary}--\r\n".encode()
    return bytes(out), boundary


def build_lines(segments, words):
    """Whisper segments (+ word list) -> [{start, end, text, words}] with junk/repeats removed."""
    words = sorted(words or [], key=lambda w: w["start"])
    lines, last, wi = [], None, 0
    for s in segments:
        text = (s.get("text") or "").strip()
        st, en = float(s.get("start", 0)), float(s.get("end", 0))
        mine = []
        while wi < len(words) and (words[wi]["start"] + words[wi]["end"]) / 2 <= en + 0.05:
            w = words[wi]
            wi += 1
            if (w["start"] + w["end"]) / 2 >= st - 0.05 and str(w.get("text", "")).strip():
                mine.append({"start": round(float(w["start"]), 3), "end": round(float(w["end"]), 3),
                             "text": str(w["text"]).strip()})
        if not text or (float(s.get("no_speech_prob", 0)) > 0.6 and float(s.get("avg_logprob", 0)) < -1.0):
            continue                                       # probably not singing
        if last and text == last["text"] and st - last["end"] < 1.0:
            last["end"] = round(en, 3)                     # merge exact repeats back to back
            continue
        last = {"start": round(st, 3), "end": round(en, 3), "text": text}
        if mine:
            last["words"] = mine
        lines.append(last)
    return lines


def vocals_mp3(media_path, progress):
    """Demucs voice stem -> small 16 kHz mono mp3 (what we upload)."""
    import subprocess
    work = tempfile.mkdtemp(prefix="ly_")
    progress(5, "Separating the voice from the music (a few minutes)")
    st = os.path.join(work, "stereo44.wav")
    analysis.to_wav(media_path, st, 44100, 2)
    vocals = analysis.separate_vocals(st, os.path.join(work, "vocals.wav"))
    mp3 = os.path.join(work, "vocals.mp3")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", vocals, "-ac", "1", "-ar", "16000",
                    "-b:a", "48k", mp3], check=True)
    return mp3


def from_groq(media_path, duration, model_name, progress, key):
    import urllib.error
    import remote
    mp3 = vocals_mp3(media_path, progress)
    data = open(mp3, "rb").read()
    if len(data) > 24 * 1024 * 1024:
        raise LyricsError("The song is too long for the online lyrics AI (25 MB limit).")
    model = GROQ_MODELS.get(model_name, "whisper-large-v3")
    progress(70, "The online AI is listening to the singing")
    body, boundary = _multipart(
        [("model", model), ("response_format", "verbose_json"), ("temperature", "0"),
         ("timestamp_granularities[]", "segment"), ("timestamp_granularities[]", "word")],
        "file", "vocals.mp3", data, "audio/mpeg")
    req = urllib.request.Request(GROQ_URL, data=body, method="POST", headers={
        "Authorization": "Bearer " + key, "User-Agent": UA,
        "Content-Type": "multipart/form-data; boundary=" + boundary})
    try:
        with urllib.request.urlopen(req, timeout=180, context=remote._ssl_context()) as r:
            res = json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        detail = ""
        try:
            detail = json.loads(e.read().decode("utf-8")).get("error", {}).get("message", "")
        except Exception:
            pass
        if e.code == 429:
            raise LyricsError("Groq limit reached, try again in a few minutes.")
        if e.code in (401, 403):
            raise LyricsError("The Groq key was not accepted. Make a new free key at console.groq.com, "
                              "then double-click set_groq_key.bat in the server folder.")
        raise LyricsError(f"The online lyrics AI failed ({e.code}). {detail}".strip())
    except Exception as e:
        raise LyricsError(f"Could not reach the online lyrics AI (Groq): {e}")
    progress(95, "Putting the lines together")
    words = [{"start": w.get("start", 0), "end": w.get("end", 0), "text": w.get("word", "")}
             for w in res.get("words") or []]
    return {"source": "groq", "language": res.get("language", ""), "model": model,
            "lines": build_lines(res.get("segments") or [], words)}

# ---------------------------------------------------------------- Whisper (on this PC)
def model_path(name):
    """Local folder of the model, or raise a friendly error if it isn't downloaded yet."""
    from faster_whisper.utils import download_model
    try:
        return download_model(name, local_files_only=True)
    except Exception:
        raise LyricsError(f"The lyrics AI ({name}) isn't downloaded on your PC yet. "
                          "Double-click download_lyrics_ai.bat in the server folder (one time), then try again.")


_ai_check = {"t": 0.0, "ok": False}


def ai_available():
    """True when a Groq key is set, or faster-whisper + a downloaded model (checked at most once a minute)."""
    if groq_key():
        return True
    if time.time() - _ai_check["t"] < 60:
        return _ai_check["ok"]
    ok = False
    try:
        from faster_whisper.utils import download_model
        for name in MODELS:
            try:
                download_model(name, local_files_only=True)
                ok = True
                break
            except Exception:
                pass
    except Exception:
        pass
    _ai_check.update(t=time.time(), ok=ok)
    return ok


def from_whisper(media_path, duration, model_name, progress):
    try:
        from faster_whisper import WhisperModel
    except ImportError:
        raise LyricsError("The lyrics AI isn't installed on your PC yet. Double-click setup_server.bat once, "
                          "then download_lyrics_ai.bat.")
    if model_name not in MODELS:
        model_name = "large-v3"
    path = model_path(model_name)

    work = tempfile.mkdtemp(prefix="ly_")
    progress(5, "Separating the voice from the music")
    st = os.path.join(work, "stereo44.wav")
    analysis.to_wav(media_path, st, 44100, 2)
    vocals = analysis.separate_vocals(st, os.path.join(work, "vocals.wav"))

    progress(35, f"Loading the lyrics AI ({model_name})")
    if model_name not in _whisper:
        _whisper.clear()                                   # keep only one model in memory
        _whisper[model_name] = WhisperModel(path, device="cpu", compute_type="int8",
                                            cpu_threads=os.cpu_count() or 4)
    model = _whisper[model_name]

    progress(40, "Listening to the singing (slowest step)")
    segments, info = model.transcribe(
        vocals, beam_size=5, vad_filter=True,
        vad_parameters={"min_silence_duration_ms": 700},
        condition_on_previous_text=False,     # stops Whisper repeating one line forever
        no_speech_threshold=0.6,
        word_timestamps=True,
    )
    segs, words = [], []
    for s in segments:
        if duration > 0:
            progress(40 + 58 * min(1.0, s.end / duration), "Listening to the singing (slowest step)")
        segs.append({"start": s.start, "end": s.end, "text": s.text,
                     "no_speech_prob": s.no_speech_prob, "avg_logprob": s.avg_logprob})
        words += [{"start": w.start, "end": w.end, "text": w.word} for w in (s.words or [])]
    lines = build_lines(segs, words)
    return {"source": "whisper", "language": info.language, "model": model_name, "lines": lines}


# ---------------------------------------------------------------- main
def get_lyrics(media_path, title, duration, source, model_name, progress=lambda p, m: None):
    if duration <= 0:
        try:
            duration = float(analysis.sf.info(media_path).duration)
        except Exception:
            duration = 0.0
    if source != "ai":
        progress(2, "Looking in the lyrics database")
        r = from_lrclib(title, duration)
        if r:
            progress(100, "Done")
            return r
        if source == "db":
            raise LyricsError("This song wasn't found in the lyrics database. Try \"Search again\" with the "
                              "song name (and singer), or let the AI listen to the singing.")
    key = groq_key()
    if key:
        r = from_groq(media_path, duration, model_name, progress, key)
    elif ai_available():
        r = from_whisper(media_path, duration, model_name, progress)
    else:
        raise LyricsError("The lyrics AI isn't set up yet. Make a free key at console.groq.com (no card "
                          "needed), then double-click set_groq_key.bat in the server folder.")
    if not r["lines"]:
        raise LyricsError("The AI didn't hear any singing in this song.")
    progress(100, "Done")
    return r
