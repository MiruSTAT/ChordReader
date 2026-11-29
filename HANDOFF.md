# Chord Reader — HANDOFF (for the next chat / AI)

Last updated: 2026-11-29 (J + word timings + sections pushed, see section 17). Owner: Raphael (GitHub **MiruSTAT**, Hugging Face **Mirukusama**).
Read this first, then do **"NEXT CHAT — TO DO"** right below (details are in the numbered sections).

## ★ NEXT CHAT — TO DO (owner asked 2026-11-29: "complete the rest in the next chat")
Do items 1–4 only. Owner rules: short summary first, wait for "go" on big changes; concise replies. The owner already said
these should be done, so one short summary of the whole list + "go" is enough. Push to GitHub (CI builds the
APK), then copy changed files to `C:\Users\USER\Desktop\ChordReader` (device_commit_files) and check md5.
1. **First ask for test results** of v1.0.8–v1.0.11 (sections 14–16): database lyrics on the song that was
   wrong, progress bar, Large/Extra-large text, full screen (landscape too), export PDF/picture/Word on a
   Thai song. Fix anything broken before new work.
2. ~~**J. Lyrics AI via Groq**~~ DONE (section 17) (section 13 J) — server only. Owner needs a free key from console.groq.com;
   `start_server.bat` asks once → `server/config.json` `groq_key`. `lyrics.ai_available()` must return True
   when the key is set (app greys the AI button from `/health` `lyrics_ai`). Order: Groq → local Whisper →
   friendly error. 429 → "Groq limit reached, try in a few minutes". App Settings "Lyrics AI model" →
   Groq large-v3 / turbo (pref `lyrics_model`; server maps it).
3. ~~**Word timings → exact chord placement**~~ DONE (section 17): Groq `timestamp_granularities[]=word`; save `words` per line in
   lyrics.json (`LyricLine.words` = list of {start,end,text}); `buildSongbook` uses real word times when
   present, else the current letter-spread estimate. Exports use the same rows automatically.
4. ~~**[Verse]/[Chorus] labels**~~ DONE (section 17) in the Songbook (and exports): find repeated lyric lines/blocks (normalised
   text similarity) → the most repeated block = Chorus, others Verse 1/2…, Bridge for a one-off block late in
   the song. Keep [Intro]/[Instrumental]/[Outro]. Let the owner rename a label by tapping it (save in lyrics.json).
NOT in the next chat (owner 2026-11-29): **K** (move server online) and **E** (API for other apps) —
postponed; only start them when the owner asks.
K research was already done (2026-11-29, before the owner postponed it): Hugging Face Spaces Gradio/Docker
now need PRO; Oracle Always Free A1 halved to 2 OCPU / 12 GB (card needed at sign-up); Render free 512 MB /
0.1 CPU (too small); Modal Starter $0 + $30/month credits, per-second billing (best fit, untested).
Re-check these limits before building — they change often.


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

## 10. Done on 2026-11-29 (build v1.0.5, commit after 1ef8cff) — NOT yet tested on the owner's phone/PC
6. **Internet access**: `server/remote.py`. `start_server.bat` downloads `cloudflared.exe` once (curl, ~60 MB);
   on startup the server runs `cloudflared tunnel --url http://localhost:7860` (quick tunnel, URL changes each
   restart), parses the `*.trycloudflare.com` URL, POSTs it to ntfy.sh topic `chordreader-<code>` (re-posted
   every 3 h because ntfy keeps ~12 h). Connection code = 12 chars, made once in `server/config.json` (gitignored),
   printed in the server window. Middleware: requests with `cf-connecting-ip`/`cf-ray` (= came via tunnel) need
   header `X-Access-Code`; LAN requests don't. App: Settings "Use it away from home" code field (pref
   `remote_code`); `MainViewModel.findServer()` tries home URL first, then reads ntfy
   (`ServerApi.lookupTunnel`, `/json?poll=1&since=all`, last https message). Friends only need APK + code.
   Env `CR_TUNNEL=0` turns it off.
7. **Lyrics**: `server/lyrics.py`, `POST /lyrics` (file, title, duration, source=auto|ai, model=large-v3|large-v3-turbo).
   auto = LRCLIB search (title cleaned, "artist - track" guesses, synced only, duration within 4 s) then Whisper.
   Whisper = faster-whisper int8 CPU on Demucs vocals stem (`analysis.separate_vocals`, 16 kHz mono), VAD on,
   condition_on_previous_text=False, language auto. Model must be pre-downloaded with
   `server/download_lyrics_ai.bat` (otherwise a friendly error); `faster-whisper` added to requirements →
   owner must re-run `setup_server.bat`. `KMP_DUPLICATE_LIB_OK=TRUE` set (torch + ctranslate2 OpenMP clash).
   Cache `<hash>_lyrics_<source>_<model>_v1.json`. App: `lyrics.json` per song (`Lyrics`/`LyricLine` in Data.kt),
   Song screen tabs Chords / Lyrics / Both (split), current line highlighted + auto-scroll, tap line → edit /
   play from here; "Get lyrics again" in More options. Settings: source + model radios.
   Job cleanup now only forgets FINISHED jobs after 6 h.
9. **Thumbnails**: `YouTubeAudio.saveThumbnail` → `thumb.jpg` (mqdefault), `SongMeta.thumb`; old YouTube songs
   get theirs on app start; ♪ / 🎙 placeholder otherwise.
   Not testable from the cloud sandbox: LRCLIB, ntfy, cloudflared (network blocked) — check on the owner's PC.

## 11. Owner feedback on v1.0.5 (2026-11-29) — NEXT UPDATES (not started)
Owner rule: for big changes, give a short summary first and wait for "go". Keep replies concise.
Owner skipped `download_lyrics_ai.bat` for now (lyrics database only until then).

### PLAN FOR THE NEXT CHAT (owner approved 2026-11-29: "do it all in one go")
Batch 1 (one build, v1.0.7): **B** recordings kept on failure, **C** live chords noise gate + sensitivity,
**D** quiet parts (loudness-normalised chord copy, cache `_v3`), **F** songbook view (replaces the "Both" tab).
Batch 2 (separate chat/build): **E** API for other apps (needs yt-dlp + Deno on the PC → owner installs).
A is DONE: owner confirmed mobile data works after the certifi fix (2026-11-29).

### A. Internet access — FIXED (confirmed working on mobile data, 2026-11-29)
**Fix attempt pushed (v1.0.6, 2026-11-29) — waiting for owner test:**
- `remote.py`: tunnel now points at `http://127.0.0.1:7860` (was `localhost` → on Windows can resolve to IPv6
  `::1` while uvicorn listens on IPv4 only → Cloudflare "connection refused"). Prints "[OK] Address sent to ntfy.sh",
  then self-tests its own tunnel `/health` with the code → "[OK] Internet test passed" / "[!!] Internet test FAILED: …".
  Code check ignores case/spaces/dashes.
- App: `ServerApi.normCode()` (user can type the code without dashes); error says which step failed:
  noAddress (nothing on ntfy for this code) / wrongCode (401) / noAnswer (URL found, no answer).
- Owner test result: tunnel + self-test OK, but posting to ntfy failed: `SSL: CERTIFICATE_VERIFY_FAILED certificate
  has expired` (venv Python's CA list on Windows). Fixed: `remote._ssl_context()` uses certifi; backup = `curl.exe`
  (Windows cert store). Server-only fix, no new APK needed — owner restarts start_server.bat.
- If it still fails: get a photo of the server window, then try the suspects below.
Known facts (checked on the PC folder): `server/cloudflared.exe` downloaded OK (55 MB) and `server/config.json`
exists → `remote.py` ran and made the code. So the failure is after that. Suspects, check in this order:
1. Ask the owner for a **screenshot of the server window**: does it print "Internet access is ON: https://….trycloudflare.com"?
   - No line → cloudflared didn't start/connect (Windows Firewall/SmartScreen blocking cloudflared.exe, or ISP blocks
     Cloudflare's tunnel port 7844 → try `--protocol http2`).
   - Line shown → test that URL + `/health` in the phone browser on mobile data (expect 401 without code = tunnel OK).
2. ntfy publish failing ("could not post the address" line) or ntfy.sh blocked → app never finds the URL.
   Add a fallback: Settings field to paste the tunnel URL manually, and show the found URL in "Test connection".
3. App side: `ServerApi.lookupTunnel` / `findServer()` — make "Test connection" show WHICH step failed
   (ntfy lookup / URL found but health failed / wrong code 401) instead of one generic message.

### B. Recordings are lost when the connection fails
Cause: `startRecording` moves the temp file into the new song folder, and `runNewSong` deletes that folder on any
error. Fix: on failure for recordings (and phone files), keep the folder as a song with status "not read yet"
(meta without analysis) + "Read chords" retry button on the song row/screen. Never delete user recordings.

### C. Live chords too sensitive (background noise / "air" becomes chords)
`music/LiveAudio.kt` (FFT→chroma→templates). Add: noise gate on RMS (auto-calibrate room noise for ~1 s when
the screen opens, gate = noise floor × margin), minimum chroma "peakiness"/template-score confidence, and require
the same chord for ~300–500 ms before showing it (hold/hysteresis). Show "—" when below the gate.
Add a Sensitivity slider (Low / Medium / High) so the owner can tune it.

### D. Soft sounds not detected by the chord reader (server) — find a middle ground
Owner doesn't want it over-sensitive. Plan: loudness-normalise before chord recognition (ffmpeg `dynaudnorm`
or `loudnorm` on the copy used by lv-chordia only, not beats), so quiet passages get chords; keep "N" (no chord)
where it is truly silent (RMS below a floor). Bump cache to `_v3`. Maybe a Settings toggle "Hear quiet parts".

### F. Songbook view (owner sent 4 example pictures 2026-11-29)
Chords written above the lyric words, line by line (like printed Thai/English worship songbooks; Ultimate-Guitar
style with [Intro]/[Verse] labels). Needs lyrics with word timings to place each chord over the right word.
Plan to be agreed with the owner before building.

### E. Chord Reader as an API for other apps (e.g. owner's Youth Alpha / Base44 app)
Goal: another app sends a song link → gets chords back, shown in Chord Reader's own live format.
Proposed design (to confirm with owner):
- `POST /api/v1/songs {url}` (header `X-Api-Key`, keys in `config.json`) → `{id}`; `GET /api/v1/songs/{id}` →
  status + same JSON as `/analyze`.
- Download on the PC: needs yt-dlp + Deno JS runtime on Windows (winget `DenoLand.Deno`); home IP is usually OK.
- `GET /view/{id}` → a web page with the YouTube embed player (IFrame API `getCurrentTime()`) driving the same
  NOW/NEXT + bar grid → other apps just open/iframe this link. Works through the Cloudflare tunnel (needs A fixed).
- Optional later: `chordreader://` deep link so other apps can open the Android app directly.

## 12. Batch 1 pushed 2026-11-29 (B, C, D, F) — NOT yet tested on the owner's phone
Compile was not checked locally: if CI fails, read the `::error::` lines.
- **B** `MainViewModel.runNewSong`: once audio exists it is never deleted on error (any source) or on cancel
  (recordings/phone files). Saved as meta without analysis.json = "Chords not read yet" (`SongStore.hasAnalysis`);
  Home row shows red text + "Read chords" (→ `reanalyse`), Song screen shows a Read chords button.
- **C** `music/LiveAudio.kt`: 1 s room-noise calibration (30th percentile RMS, then slow tracking), gate =
  floor × margin, chroma peakiness (top-3 share) + min template score, hold time before showing a chord.
  Sensitivity Low/Medium/High (pref `live_sens`) = margin 4.0/2.6/1.8, score .74/.67/.60, peak .46/.41/.36,
  hold 500/380/280 ms. Live screen: red gate line on the level bar, "Check the room noise again".
- **D** server `analysis.py`: `louder_quiet_parts()` = ffmpeg `dynaudnorm=f=300:g=15:p=0.9:m=8` on the copy the
  chord model reads (beats use original); `silent_beats()` → beats < −45 dB below the 95th-percentile beat RMS = "N".
  `/analyze` form field `quiet` (1/0), cache `<hash>_<mode>[_loud]_v3.json`. App Settings "Hear quiet parts"
  (pref `quiet_parts`, default on). Tested with a synthetic file: quiet part +12 dB, silence stays N.
  Owner must restart start_server.bat, then re-read songs.
- **F** `ui/SongbookPane.kt`: "Songbook" tab replaces "Both". `buildSongbook()` spreads each LRC line's time over
  its letters and puts each chord change over the word sung then; gaps > max(4 s, 2 bars) become
  [Intro]/[Instrumental]/[Outro] chord rows. Tap a line → edit/play dialog. No [Verse]/[Chorus] labels yet
  (would need section detection). Whisper word timestamps could make placement exact later.
- Batch 2 (**E**, API) not started. A is done.

## 13. Build plan v1.0.8 (G, H, I) — DONE, see section 14
Owner rule still applies: short summary, wait for "go". Owner already asked for these, so the summary can be brief.

### G. Text-size layout bug (owner found it)
With Large/Extra large text the "No lyrics yet" card is taller than the space left (pane is `weight(1f)` under
NOW/NEXT + chord pictures, and `LyricsPane`'s Column does not scroll) → the **Get lyrics** button is cut off.
Fix:
- `LyricsPane`: when lyrics == null (or a task card shows), make the column `verticalScroll`; put the button(s)
  FIRST in the card, the explanation text under it.
- Check the same on every screen at Extra large: lyrics task/error cards, Songbook pane, Song screen options
  panel (fixed `height(260.dp)`), Live screen, Record screen, Home task card. Anything with a fixed height or
  inside a `weight(1f)` area must scroll.
- Consider hiding the chord-picture LazyRow automatically when the screen is short (or a "hide pictures" toggle
  on the Song screen) so the lyrics/songbook area gets more room.

### H. Lyrics: choose database or AI per song + wrong-song fix
Owner: "Get lyrics" gave lyrics of the WRONG song (from LRCLIB).
Cause (server/lyrics.py `from_lrclib`): takes all search results (incl. loose `q=` search) and picks the one
with the closest DURATION (within 4 s) — never checks the title matches. Any song of similar length can win.
Server fix:
- Score each result: title similarity (normalised words, Thai too; e.g. `difflib.SequenceMatcher` on
  cleaned track name vs cleaned YouTube title, plus artist match bonus) AND duration ≤ 4 s.
  Require similarity ≥ ~0.6; otherwise return None (→ "not found in the database").
- Return `match` ("Artist – Track") and `score` in the result (already returns `match`).
- Add `source=db` (database only, never AI). Cache key already has the source in it; bump lyrics cache to `_v2`.
App:
- Replace the single "Get lyrics" button with two: **"Find in lyrics database"** (fast) and
  **"AI listens to the singing"** (slow, 10–20 min; greyed text "AI not downloaded on the PC" if the server says
  so — add `GET /health` field `lyrics_ai: true/false`).
- After database lyrics arrive, show at the top of the lyrics/songbook pane:
  "From database: <Artist – Track>" + button **"Wrong song? Let the AI listen instead"** and "Search again".
- The Settings "Lyrics" source choice becomes unnecessary (the two buttons decide) → remove it; keep the AI model choice.
- "Get lyrics again" in More options → same two choices.

### I. Lyrics progress you can see (owner: "no loading, how do I know when it's finished?")
- Show the lyrics task card (step + % + Cancel) in EVERY tab (Chords/Lyrics/Songbook), e.g. a thin bar under
  NOW/NEXT, not only inside LyricsPane.
- When done: "Lyrics ready ✓" snackbar/text and switch to the Songbook tab.
- **Owner decided (2026-11-29): NO automatic lyrics lookup.** The app never searches the database (or runs the AI)
  until the owner presses one of the two buttons.

### Still open after that
- **E** API for other apps (Batch 2) — needs yt-dlp + Deno on the PC.
- [Verse]/[Chorus] labels in the Songbook; Whisper word timestamps for exact chord placement.

### J. Lyrics AI online via Groq (owner decision 2026-11-29: "don't take space on the PC, make most things online")
Owner did NOT download the local Whisper models (would be ~3 GB in `C:\Users\USER\.cache\huggingface\hub\`).
Use Groq's free Whisper API instead (same models, seconds per song, no download):
- Free plan (checked 2026-11-29, console.groq.com docs): 20 req/min, 2,000/day, 7,200 audio s/hour,
  28,800 audio s/day, 25 MB per upload. Models `whisper-large-v3` (WER 10.3%) / `whisper-large-v3-turbo` (12%).
  OpenAI-compatible endpoint `https://api.groq.com/openai/v1/audio/transcriptions`
  (`response_format=verbose_json`, `timestamp_granularities[]=segment` and `word` → word timings for the Songbook!).
- Server `lyrics.py`: new `from_groq()`. Still separate vocals on the PC with Demucs (already installed, better
  accuracy), encode vocals as 16 kHz mono **mp3/opus** with ffmpeg (~1 MB per song, far under 25 MB), POST with
  key. Keep the same line filtering (no_speech / repeats). Save words per line → Songbook places chords exactly.
- Key: owner makes a free key at console.groq.com (no card). `start_server.bat` asks once and stores it in
  `server/config.json` (gitignored) as `groq_key`. Never put the key in the app or the repo.
- Order for the "AI listens" button: Groq if a key is set → else local Whisper if downloaded → else friendly error
  "Add a Groq key (free) — run start_server.bat". Rate-limit 429 → message "Groq limit reached, try in a few minutes".
- App Settings: replace "AI model" with "Lyrics AI: Groq large-v3 (accurate) / Groq turbo (faster)".
- `download_lyrics_ai.bat` stays only as an optional offline backup; README/handoff say it's not needed.
- Privacy note for the owner: only the separated vocals are sent to Groq.

### K. Move more of the server online (investigate, ask owner before building)
Owner wants as little as possible on the PC. Today the PC holds venv (torch, Demucs, Beat This!, lv-chordia —
several GB) + runs chord reading. Note: the PHONE downloads YouTube audio, so a cloud server would not hit
YouTube IP blocks for `/analyze` (it only receives uploaded audio). Options to check (verify current free limits
with real sources before proposing):
- Hugging Face Spaces with the **Gradio SDK on free CPU basic** (Docker Spaces were paid when checked earlier —
  re-check whether Gradio CPU Spaces are still free and their RAM/sleep rules). Chord reading on 2 vCPU would be
  slower than the PC; Spaces sleep after inactivity (first request wakes it, ~1 min).
- Keep the PC as a fallback (app already tries home URL → internet); add a "cloud server" URL as a third option.
- Demucs ("vocal removal" mode and vocals for lyrics) is the heaviest part — maybe keep that optional.
Present the owner a short comparison (speed, limits, what stays on the PC) and wait for "go".

## 14. v1.0.8 pushed 2026-11-29 (G, H, I) — NOT yet tested on the owner's phone/PC
Owner must restart `start_server.bat` (server changed) and install the new APK.
- **H server** `lyrics.py`: `title_score()` (NFKC, lower, letters/digits only → works for Thai) = best of
  SequenceMatcher(track vs title parts) and "share of the title the track name covers" (artist removed),
  +0.1 if the artist is in the title. Needs score ≥ 0.75 AND duration ≤ 4 s, else None. Tested with fake
  results: right Thai/English songs found, same-length wrong songs and partial names rejected.
  `source=db` = database only (no file upload needed; cache key = sha256(title|round(duration)),
  `<key>_lyrics_db_v2.json`); not found → friendly LyricsError. AI cache now `_v2`.
  `GET /health` has `lyrics_ai` (faster-whisper + a downloaded model; checked once a minute).
  When Groq (J) is added, `ai_available()` must also return True if `groq_key` is set.
- **H app**: Settings lyrics source removed (pref `lyrics_source` gone), "Lyrics AI model" kept.
  `vm.getLyrics(id, "db"|"ai", query?)`, `vm.checkLyricsAi()` (on song open) → `vm.lyricsAi`.
  No-lyrics card: "Find in lyrics database" / "AI listens to the singing" (disabled + note when lyrics_ai=false)
  / "Search the database with another name" (dialog, editable name). `Lyrics.match` saved in lyrics.json;
  `LyricsSourceBar`: "From database: Artist - Track" + "Wrong song? Let the AI listen instead" + "Search again".
  More options: same two choices.
- **I**: `LyricsStatusBar` under NOW/NEXT in every tab (step + % + Cancel, error + OK, "Lyrics ready ✓" 5 s);
  on success the screen switches to Songbook (`vm.lyricsReady`). Old lyrics stay visible while working.
  Never automatic: only the buttons start a lookup.
- **G**: no-lyrics card scrolls, buttons first. Options panel = max 40% of screen height (was fixed 260 dp).
  Record screen scrolls (Home = LazyColumn, Live/Settings already scrolled). Chord pictures hide automatically
  on Lyrics/Songbook tabs when text size > Normal or screen < 700 dp; "Show chord pictures" switch in
  More options overrides it for that song.

## 15. v1.0.10 pushed (v1.0.9 build failed, fixed) 2026-11-29 — full-screen view (NOT yet tested on the owner's phone)
`SongScreen`: drawn corner-bracket button (`FullScreenIcon`) after the Chords/Lyrics/Songbook tabs → `full`.
Full screen hides header, big NOW/NEXT, chord pictures, database bar and player controls; shows a strip
(NOW → NEXT, Play/Pause, ✕ Exit) + the tabs + the pane. System bars hidden (WindowInsetsControllerCompat,
swipe shows them briefly), `keepScreenOn` while full, `BackHandler` leaves full screen first.
Landscape already works (activity handles orientation in configChanges, no orientation lock).

## 16. v1.0.11 pushed 2026-11-29 — Export (PDF / picture / Word) — NOT yet tested on the owner's phone
More options → "Export: PDF / picture / Word" dialog: format radio, "Include chord pictures" switch
(default = Settings chord pictures; instrument = Settings guitar/piano/both). Made on the phone, then the
Share menu opens (FileProvider `${applicationId}.files`, `res/xml/file_paths.xml` → cache/exports/).
- `export/ExportModel.kt`: `ExportSong` + `Part` (Label / Words / Chords / Bars), pure Kotlin.
  `SongScreen.exportParts()`: songbook rows if lyrics, else chord chart (bars, chord where it changes).
  Chords exactly as on screen (transpose, capo, simple).
- `export/Exporter.kt`: A4 595×842 pt layout of blocks drawn with Android Canvas → PDF (PdfDocument),
  PNG (one image per page, 2×), footer "title · page n / N". Guitar/piano pictures redrawn on Canvas.
- `export/DocxWriter.kt`: hand-written .docx zip. Lyrics lines = borderless one-row tables (chord over word per
  cell, noWrap) because Courier alignment broke for Thai (Thai glyphs narrower). Chord chart = Courier text.
  Chord pictures = one embedded PNG. Tested on a PC with kotlinc (from GitHub releases) + LibreOffice render.

## 17. Pushed 2026-11-29 (J, word timings, sections) — NOT yet tested on the owner's phone/PC
Changed files: `server/lyrics.py`, `server/app.py`, `server/remote.py`, `server/start_server.bat`,
new `server/set_groq_key.bat`, `README.md`, app `data/Data.kt`, `MainViewModel.kt`, `ui/SongScreen.kt`,
`ui/SongbookPane.kt`, `ui/SettingsScreen.kt`, new `ui/SongbookBuild.kt` (BookWord/BookRow/buildSongbook moved here).
- **J server**: `lyrics.from_groq()` = Demucs vocals → 16 kHz mono 48k mp3 (ffmpeg) → POST
  `api.groq.com/openai/v1/audio/transcriptions` (multipart by hand, urllib + certifi context from remote.py),
  `verbose_json`, `timestamp_granularities[]` segment + word, temperature 0. Model map large-v3 →
  `whisper-large-v3`, large-v3-turbo → `whisper-large-v3-turbo`. 429 → "Groq limit reached, try again in a few
  minutes"; 401/403 → "key not accepted". `groq_key()` re-reads config.json each call (no restart needed).
  `ai_available()` True when a key is set. Order: Groq → local Whisper (if downloaded) → friendly error.
  `remote.ask_groq_key()` runs from start_server.bat once (`groq_asked` flag); `set_groq_key.bat` changes it.
  AI cache `<hash>_lyrics_<source>_<model>_<groq|local>_v3.json`.
- **Words**: `build_lines()` shared by Groq + local Whisper (`word_timestamps=True` now); each line gets
  `words` [{start,end,text}] by word midpoint inside the segment. App `LyricWord`, `LyricLine.words`,
  `LyricLine.toJson/fromJson`. Editing a line's text drops its words (falls back to the estimate).
  `placeChords()`: AI timings → each word's char offset in the line (indexOf from a cursor, never starting
  on a Thai mark, needs ≥60% of words found) → chord goes on the word sung at its time (+0.1 s); pieces are cut
  at spaces AND at chord offsets (`BookWord.glue` = no space before it on screen; exports add a small space).
  Without timings: same letter-spread estimate as before, snapped to whole words.
- **Sections**: `autoSections()` — lines grouped by similarity (edit distance ≥ 0.8); the 2–10-line run that
  repeats most (times × length) = Chorus; other blocks (split by chorus / long gaps) = Verse 1, 2…; a one-off
  block after the 2nd chorus, before a chorus or at the end, ≤ 8 lines = Bridge; a block starting like the chorus
  (half its lines chorus lines) = Chorus. `sectionLabels()` = auto + owner names (`Lyrics.sections`, key = line
  index, "" = no label; saved in lyrics.json). Line dialog has "Section name above this line".
  Labels show above lyric rows on screen and as `Part.Label` in exports.
  Tested with kotlinc (fake V C V C Bridge C + partial C song, Thai line with word timings): all correct.
