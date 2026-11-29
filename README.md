# Chord Reader — setup guide

Everything is free. About 30 minutes the first time, mostly waiting.

```
android/   → the phone app (GitHub builds it into an APK for you)
server/    → the chord-reading server (runs on your PC)
.github/   → the instructions GitHub uses to build the APK
```

---

## Part 1 — Run the chord server on your PC (one time, ≈10 min)

Hugging Face now charges for this kind of server, so your own PC does the chord reading (free).

1. Open `Desktop\ChordReader\server` and double-click **setup_server.bat**.
   It installs Python, ffmpeg and the chord AI. Click **Yes** if Windows asks.
   (If it says Python was just installed, double-click it once more.)
2. Double-click **start_server.bat**. A window shows your server address, e.g.
   **`http://192.168.1.5:7860`**. Keep that window open while using the app.
3. If Windows Firewall asks, tick **Private networks** → **Allow**.

> Your phone must be on the same Wi-Fi as your PC. The first song is slower (the AI models download once).
> **Away from home:** the server window also shows a **connection code**. Type it in the app under
> Settings → *Use it away from home*. The app then finds your PC over the internet (free Cloudflare tunnel).
> Friends can use the same APK + code. Your PC must stay on with the window open.
>
> **Lyrics AI (free, online):** make a free key at **console.groq.com** (no card). `start_server.bat` asks for it once,
> or double-click **set_groq_key.bat**. Only the separated singing voice is sent to Groq.
> `download_lyrics_ai.bat` (local Whisper, ~3 GB) is only an optional offline backup.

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
3. Open **Chord Reader** → **Settings** → type the address from the server window → **Test connection**.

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
