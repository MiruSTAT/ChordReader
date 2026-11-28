# Chord Reader — HANDOFF (for the next chat / AI)

Last updated: 2026-11-29. Owner: Raphael (GitHub **MiruSTAT**, Hugging Face **Mirukusama**).
Read this first, then continue with **"Next updates"** at the bottom.

---

## 1. What it is
A Chordify-style Android app: paste a YouTube link (or pick a phone file) → chords shown on a
beat grid that follows the music, with guitar shapes, transpose, capo, speed, chord edits, saved songs.

## 2. Links
- Repo: https://github.com/MiruSTAT/ChordReader (public)
- Latest APK (always newest): https://github.com/MiruSTAT/ChordReader/releases/latest/download/ChordReader.apk
- Local copy on the owner's PC: `C:\Users\USER\Desktop\ChordReader` (same files as repo)

## 3. Architecture
```
Phone app (Kotlin/Compose APK)
  ├─ YouTube download ON THE PHONE (NewPipeExtractor v0.26.5)   ← phone IP, so YouTube allows it
  ├─ or pick audio/video file (video → audio extracted with MediaExtractor/MediaMuxer)
  └─ upload audio → PC server over home Wi-Fi (http://<PC-IP>:7860)
PC server (FastAPI, Python 3.11, Windows)
  ffmpeg → [Demucs harmony stem if "vocal removal"] → Beat This! (beats/downbeats, librosa fallback)
  → lv-chordia (chord model) → snap chords to beats → key estimate → JSON
Phone polls /job/{id}, saves result, plays audio locally with MediaPlayer and highlights the grid.
```

## 4. Key decisions (and why)
- **No yt-dlp on Android**: since yt-dlp 2025.11.12 YouTube needs an external JS runtime (Deno) that Android
  apps don't have (Seal app breaks). We use **NewPipeExtractor** instead (`yt/YouTubeAudio.kt`): downloads the
  progressive audio stream in 512 KB pieces using `&range=..&rn=..`, POST body `{0x78,0}`, user agent picked with
  `YoutubeParsingHelper.is*StreamingUrl` — same as NewPipe's YoutubeHttpDataSource.
  If YouTube breaks it: bump the NewPipeExtractor version in `android/app/build.gradle.kts`.
- **Server runs on the owner's PC**, not the cloud: Hugging Face Docker Spaces now need a paid plan, and cloud
  IPs get YouTube-blocked anyway. Owner chose "My PC (free)".
- **Same signing key every build** (`android/app/chordreader.keystore`, password `chordreader`) → updates install
  over the old app, data kept. Android always needs the user to tap Install for sideloaded updates.
- `usesCleartextTraffic="true"` because the server is plain http on the LAN.
- Debug APK build (no minify). Versions: AGP 8.7.3, Kotlin 2.0.21, Gradle 8.11.1 (via setup-gradle in CI),
  compileSdk 35, minSdk 26, Compose BOM 2024.10.01, OkHttp 4.12.0, desugar_jdk_libs_nio 2.1.4.

## 5. Build & release (no Android Studio needed)
`.github/workflows/build-apk.yml`: every push → builds `assembleDebug` → publishes Release `v1.0.<run#>` with
`ChordReader.apk`. On failure, compile errors are echoed as `::error::` annotations.
First build compiled successfully (v1.0.1). Add `[skip ci]` to a commit message to skip a build.

## 6. Server on the PC
- `server/setup_server.bat` (one time): installs Python 3.11 + ffmpeg via winget, makes `venv`, pip installs
  `requirements.txt` (torch 2.4.1 CPU, lv-chordia, beat-this, demucs 4.0.1, librosa, fastapi...).
- `server/start_server.bat`: prints `http://<LAN-IP>:7860`, runs `uvicorn app:app --host 0.0.0.0 --port 7860`.
- API: `GET /health`, `POST /analyze` (file, mode=`standard|vocal_removal`) → `{job_id}`, `GET /job/{id}`.
- Results cached by file hash in `server/cache/<hash>_<mode>_v2.json` (env `CR_CACHE` overrides). Bump `_vN` when
  the pipeline changes so old results are re-analysed. JSON has `beats_tracked` / `beats_added` for checking.
- `server/Dockerfile` + `server/README.md` are leftovers from the Hugging Face plan (unused now).
- PC: Ryzen 5 4600G, 16 GB RAM, no GPU, Windows 11. **Internet is slow (~140 kB/s)** → big downloads take hours.

## 7. App files (android/app/src/main/java/app/chordreader/)
| File | What |
|---|---|
| `MainActivity.kt` | `ChordApp` (NewPipe.init), activity, Share-intent from YouTube, screen switch |
| `MainViewModel.kt` | state, start YouTube/file job, upload + poll, reanalyse, settings |
| `yt/OkDownloader.kt`, `yt/YouTubeAudio.kt` | NewPipe downloader + chunked stream download |
| `data/Data.kt` | `SongMeta` (meta.json), `Analysis` (analysis.json), `SongStore`, `Prefs` |
| `data/ServerApi.kt`, `data/AudioExtract.kt` | server calls; video→m4a |
| `music/Chords.kt`, `music/GuitarShapes.kt` | parse/transpose/simplify chords; guitar shapes |
| `ui/Theme.kt`, `HomeScreen.kt`, `SettingsScreen.kt`, `SongScreen.kt`, `ChordDiagram.kt` | UI |
| `ui/PianoDiagram.kt` | `PianoKeyboard` canvas + piano chord card (`Chords.pianoKeys`) |
| `ui/RecordScreen.kt` | `MicRecorder` (MediaRecorder AAC .m4a) → `vm.startRecording` → server |
| `ui/LiveScreen.kt`, `music/LiveAudio.kt` | on-phone tuner (YIN) + live chords (FFT→chroma→templates) + lit piano keys |
Songs are stored in app storage: `files/songs/<id>/{audio.*, analysis.json, meta.json}`.
Chord edits are stored per beat index in the ORIGINAL key.

## 8. Status (tested)
- Owner installed the app, connected to the PC server ("✓ Connected"), and analysed songs:
  "I Was Made to Praise You" (Key E, 78 BPM), "PURPEECH – ไม่มีวันไหนที่ไม่คิดถึง" (Key A, 136), "Caravan" (Key C, 143).
- Owner feedback: works well generally, misses some chords, **misses a lot near the end of songs**.

---

## 9. Done on 2026-11-29 (build after commit 867e17e)
1. End-of-song chords: cause = beat tracker stopping early in outros/fades (last beat stretched to the end → one
   chord). `complete_beats()` fills gaps at the median beat spacing and extends to start/end; `complete_bar_starts()`
   continues bar lines. App also stretches its clock if phone and server durations differ (>0.5 s and >0.5%).
   Owner must restart the server (cache moved to `server/cache/`, v2) and re-analyse to see the fix.
2. Piano chords: Settings "Chord pictures" → Guitar / Piano / Both (pref `instrument`). Piano ignores capo.
3. Recorder: Home → "Record with the microphone" (RECORD_AUDIO), max 15 min.
4. Tuner & live chords: Home card → Live screen (tabs Tuner / Live chords), 3-octave keyboard C3–B5.
5. UI fixes: buttons use `heightIn(min=…)` (text scale no longer clips), Settings radios are whole-row Choice rows,
   text size is a radio list.
   Not yet tested on the owner's phone — ask for feedback/screenshots.

## 10. Next updates (still to do)
Owner rule: for big changes, give a short summary first and wait for "go". Keep replies concise.

6. **Access outside home Wi-Fi**: Cloudflare quick tunnel started by `start_server.bat` (free, public https).
   URL changes each restart → make the app pick it up automatically (e.g. server publishes URL somewhere the app reads).
   PC must stay on. Friends install the same APK.
7. **Lyrics** (like YouTube auto-subtitles):
   - Settings option A: **"Lyrics database first, then AI"** (LRCLIB synced lyrics, fallback to AI)
   - Settings option B: **"AI only"**
   - AI = **Whisper large-v3** (owner wants max accuracy) via faster-whisper on CPU, run on the Demucs **vocals**
     stem, Thai + English auto-detect. Also offer **large-v3-turbo** as a model choice in Settings.
     Warn: large-v3 ≈ 3 GB one-time download (~6 h at owner's speed), ~10–20 min per song on CPU.
   - Lyrics made only when the user taps "Get lyrics". Lyrics tab + **split view** (chords top, lyrics bottom),
     current line highlighted, tap a line to edit.
9. **YouTube thumbnails** in "My songs" list (`https://i.ytimg.com/vi/<videoId>/mqdefault.jpg`; save it with the song);
   music-note placeholder for phone files / recordings.
