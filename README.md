# Chord Reader — setup guide

Everything is free. About 30 minutes the first time, mostly waiting.

```
android/   → the phone app (GitHub builds it into an APK for you)
server/    → the chord-reading server (runs on Hugging Face)
.github/   → the instructions GitHub uses to build the APK
```

---

## Part 1 — Put the server on Hugging Face (≈15 min, mostly waiting)

1. Go to **huggingface.co** → sign in → click your profile picture → **New Space**.
2. Fill in:
   - **Space name:** `chordreader`
   - **SDK:** choose **Docker** → template **Blank**
   - **Hardware:** **CPU basic (free)**
   - **Public**
   → click **Create Space**.
3. On the new Space page: **Files** tab → **Add file** → **Upload files**.
4. Open `Desktop\ChordReader\server` and drag in these 5 files:
   `Dockerfile`, `README.md`, `app.py`, `analysis.py`, `requirements.txt`
   → click **Commit changes to main**.
5. Click the **App** tab. It shows **Building** (10–15 min the first time).
   Wait until it says **Running** and shows `{"ok":true,...}`.
6. Your server address is:
   **`https://YOURNAME-chordreader.hf.space`**
   (YOURNAME = your Hugging Face username, all lowercase.)

> The free server falls asleep when unused. The app wakes it up automatically (1–2 min).

---

## Part 2 — Let GitHub build the app (≈10 min, mostly waiting)

1. Go to **github.com** → **+** (top right) → **New repository**.
   - **Name:** `ChordReader` · **Public** · tick nothing else → **Create repository**.
2. On the empty repo page click **uploading an existing file**.
3. Open `Desktop\ChordReader`, select **everything inside** (`.github`, `android`, `server`,
   `README.md`, `.gitignore`) and drag it into the browser → **Commit changes**.
4. Click the **Actions** tab. A job called **Build APK** starts (green tick when done, ≈8–10 min).
   If Actions asks you to enable workflows, click the green button.
5. When it's done, go to the repo's main page → **Releases** (right side) →
   newest release → download **ChordReader.apk**.

> **If the `.github` folder didn't upload** (no Build APK job appears): click
> **Add file → Create new file**, type the name `.github/workflows/build-apk.yml`,
> paste the content of that file from your PC, and commit.

---

## Part 3 — Install on your Android phone

1. On your phone, open the GitHub **Releases** page and download **ChordReader.apk**
   (or copy the file to your phone).
2. Open it. If asked, allow **"Install unknown apps"** for your browser / Files app.
   If Play Protect warns you, tap **More details → Install anyway** (it's your own app).
3. Open **Chord Reader** → **Settings** → paste your server address → **Test connection**.

## Using it

- **Paste a YouTube link** → **Get chords**, or
- In the **YouTube app** tap **Share → Chord Reader** (starts by itself), or
- **Choose a song or video from my phone**.

On the song screen: big **NOW / NEXT** chord, guitar shapes, a bar-by-bar grid that follows
the music (tap a box to jump there). **More options**: transpose, capo, slow-down (0.5×/0.75×),
edit chords, and "read again with vocal removal".

## Updating the app later

Upload changed files to the GitHub repo again → a new APK appears in Releases → install it over the
old one (your saved songs stay).

## If something breaks

- **"Couldn't read this YouTube link"** → YouTube changed something. Updating the
  `NewPipeExtractor` version number in `android/app/build.gradle.kts` usually fixes it.
- **Build failed (red ✗ in Actions)** → tell Claude your GitHub username; the error is
  readable from the public repo.
- Downloading from YouTube is for your personal use only.
