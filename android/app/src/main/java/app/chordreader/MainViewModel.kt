package app.chordreader

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.chordreader.data.AudioExtract
import app.chordreader.data.LyricLine
import app.chordreader.data.Lyrics
import app.chordreader.data.Prefs
import app.chordreader.data.ServerApi
import app.chordreader.data.SongMeta
import app.chordreader.data.SongStore
import app.chordreader.yt.YouTubeAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.UnknownHostException

sealed class Screen {
    object Home : Screen()
    object Settings : Screen()
    data class Song(val id: String) : Screen()
    object Record : Screen()
    object Live : Screen()
}

/** What the "working" card on the home screen shows. progress = null -> spinning bar. */
data class TaskUi(val step: String, val progress: Float?, val error: String? = null)

/** Audio for a new song + its title + thumbnail file name ("" = none). */
internal data class NewAudio(val file: File, val title: String, val thumb: String = "")

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val store = SongStore(app)
    private val prefs = Prefs(app)
    private val main = Handler(Looper.getMainLooper())

    var screen by mutableStateOf<Screen>(Screen.Home)
    var songs by mutableStateOf(store.list())
        private set
    var task by mutableStateOf<TaskUi?>(null)
    var sharedLink by mutableStateOf<String?>(null)
    var analysisVersion by mutableIntStateOf(0)
        private set
    var serverCheck by mutableStateOf<String?>(null)

    // settings (kept in sync with SharedPreferences)
    var serverUrl by mutableStateOf(prefs.serverUrl)
        private set
    var mode by mutableStateOf(prefs.mode)
        private set
    var simple by mutableStateOf(prefs.simple)
        private set
    var showShapes by mutableStateOf(prefs.showShapes)
        private set
    var textScale by mutableStateOf(prefs.textScale)
        private set
    var instrument by mutableStateOf(prefs.instrument)
        private set
    var remoteCode by mutableStateOf(prefs.remoteCode)
        private set
    var lyricsModel by mutableStateOf(prefs.lyricsModel)
        private set
    var quietParts by mutableStateOf(prefs.quietParts)
        private set
    var liveSensitivity by mutableStateOf(prefs.liveSensitivity)
        private set

    /** True when the app knows at least one way to reach the PC. */
    val hasServer: Boolean get() = serverUrl.trim().startsWith("http") || remoteCode.isNotBlank()

    fun updateServerUrl(v: String) { serverUrl = v; prefs.serverUrl = v.trim() }
    fun updateMode(v: String) { mode = v; prefs.mode = v }
    fun updateSimple(v: Boolean) { simple = v; prefs.simple = v }
    fun updateShowShapes(v: Boolean) { showShapes = v; prefs.showShapes = v }
    fun updateTextScale(v: Float) { textScale = v; prefs.textScale = v }
    fun updateInstrument(v: String) { instrument = v; prefs.instrument = v }
    fun updateRemoteCode(v: String) {
        val c = v.trim().lowercase()
        remoteCode = c; prefs.remoteCode = c; tunnelUrl = null
    }
    fun updateLyricsModel(v: String) { lyricsModel = v; prefs.lyricsModel = v }
    fun updateQuietParts(v: Boolean) { quietParts = v; prefs.quietParts = v }
    fun updateLiveSensitivity(v: String) { liveSensitivity = v; prefs.liveSensitivity = v }

    init {
        // Songs saved before thumbnails existed: fetch their YouTube picture once.
        viewModelScope.launch(Dispatchers.IO) {
            var changed = false
            for (m in store.list()) {
                if (m.thumb.isNotEmpty() || !m.source.startsWith("http")) continue
                val vid = YouTubeAudio.videoId(m.source) ?: continue
                val t = YouTubeAudio.saveThumbnail(vid, store.dir(m.id))
                if (t.isNotEmpty()) { store.writeMeta(m.copy(thumb = t)); changed = true }
            }
            if (changed) withContext(Dispatchers.Main) { songs = store.list() }
        }
    }

    private var job: Job? = null
    val busy: Boolean get() = job?.isActive == true
    /** Reads Compose state, so buttons update when a task starts/ends. */
    val working: Boolean get() = task.let { it != null && it.error == null }

    private fun step(text: String, progress: Float?) {
        main.post { if (busy) task = TaskUi(text, progress) }
    }

    fun dismissTask() { if (!busy) task = null }

    fun cancel() {
        job?.cancel()
        task = null
    }

    // ------------------------------------------------------------ start a new song
    fun startYouTube(url: String) {
        val link = url.trim()
        if (!link.startsWith("http")) {
            task = TaskUi("", null, "Please paste a full YouTube link (starts with https://)")
            return
        }
        runNewSong(link) { dir ->
            step("Downloading the song from YouTube…", 0f)
            val r = YouTubeAudio.download(link, dir) { p -> step("Downloading the song from YouTube…", p) }
            val thumb = r.videoId?.let { YouTubeAudio.saveThumbnail(it, dir) } ?: ""
            NewAudio(r.file, r.title, thumb)
        }
    }

    fun startFile(uri: Uri) {
        runNewSong("file") { dir ->
            step("Reading the file…", null)
            val ctx = getApplication<Application>()
            val name = displayName(uri) ?: "My song"
            val mime = ctx.contentResolver.getType(uri) ?: ""
            val title = name.substringBeforeLast('.')
            if (mime.startsWith("video/")) {
                step("Taking the sound out of the video…", null)
                val out = File(dir, "audio.m4a")
                if (AudioExtract.extractAudio(ctx, uri, out)) return@runNewSong NewAudio(out, title)
            }
            val ext = name.substringAfterLast('.', "audio").take(5).lowercase()
            val out = File(dir, "audio.$ext")
            ctx.contentResolver.openInputStream(uri).use { input ->
                if (input == null) throw IOException("Could not open that file")
                out.outputStream().use { input.copyTo(it) }
            }
            NewAudio(out, title)
        }
    }

    /** A finished microphone recording -> new song. The temp file is moved into the song folder. */
    fun startRecording(rec: File, title: String) {
        runNewSong("recording") { dir ->
            val out = File(dir, "audio.m4a")
            if (!rec.renameTo(out)) { rec.copyTo(out, overwrite = true); rec.delete() }
            NewAudio(out, title)
        }
        screen = Screen.Home
    }

    private fun runNewSong(source: String, getAudio: suspend (File) -> NewAudio) {
        if (busy) return
        if (!hasServer) {
            task = TaskUi("", null, "Add your server address in Settings first.")
            return
        }
        val id = System.currentTimeMillis().toString()
        val dir = store.newDir(id)
        val chosenMode = mode
        task = TaskUi("Starting…", null)
        // Once we have the audio, never throw it away: if reading the chords fails,
        // the song is kept as "chords not read yet" with a retry button.
        var got: NewAudio? = null
        fun keepUnread(): Boolean {
            val a = got ?: return false
            if (!a.file.exists() || a.file.length() == 0L) return false
            store.writeMeta(
                SongMeta(id = id, title = a.title, source = source, audio = a.file.name,
                    created = System.currentTimeMillis(), key = "", bpm = 0.0, thumb = a.thumb)
            )
            songs = store.list()
            return true
        }
        job = viewModelScope.launch {
            try {
                val na = withContext(Dispatchers.IO) { getAudio(dir) }
                got = na
                val (audio, title, thumb) = na
                val result = analyse(audio, chosenMode)
                withContext(Dispatchers.IO) {
                    store.writeAnalysis(id, result)
                    store.writeMeta(
                        SongMeta(
                            id = id, title = title, source = source, audio = audio.name,
                            created = System.currentTimeMillis(),
                            key = result.optString("key", ""), bpm = result.optDouble("bpm", 0.0),
                            thumb = thumb
                        )
                    )
                }
                songs = store.list()
                task = null
                screen = Screen.Song(id)
            } catch (e: CancellationException) {
                // cancelled: keep recordings and phone files, drop YouTube downloads (easy to get again)
                if (source.startsWith("http") || !keepUnread()) dir.deleteRecursively()
                throw e
            } catch (e: Throwable) {
                val kept = keepUnread()
                if (!kept) dir.deleteRecursively()
                task = TaskUi("", null, friendly(e) +
                    if (kept) "\n\nThe song is saved in My songs — tap \"Read chords\" on it to try again." else "")
            }
        }
    }

    /** Analyse a saved song again (e.g. with vocal removal). Edits are cleared because beats change. */
    fun reanalyse(id: String, newMode: String) {
        if (busy) return
        val meta = store.readMeta(id) ?: return
        if (!hasServer) {
            task = TaskUi("", null, "Add your server address in Settings first.")
            return
        }
        task = TaskUi("Starting…", null)
        screen = Screen.Home
        job = viewModelScope.launch {
            try {
                val result = analyse(File(store.dir(id), meta.audio), newMode)
                withContext(Dispatchers.IO) {
                    store.writeAnalysis(id, result)
                    store.writeMeta(meta.copy(edits = emptyMap(), key = result.optString("key", meta.key),
                        bpm = result.optDouble("bpm", meta.bpm)))
                }
                analysisVersion++
                songs = store.list()
                task = null
                screen = Screen.Song(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                task = TaskUi("", null, friendly(e))
            }
        }
    }

    // ------------------------------------------------------------ finding the PC
    /** Last internet address of the PC (Cloudflare tunnel), read from ntfy. */
    @Volatile private var tunnelUrl: String? = null

    /**
     * Home Wi-Fi first (fast). If that fails and a connection code is set,
     * look up the PC's current internet address and use that.
     * Returns (api, "home" | "internet") or null.
     */
    private fun findServer(): Pair<ServerApi, String>? {
        val home = serverUrl.trim()
        val code = remoteCode.trim()
        lastProblem = null
        if (home.startsWith("http")) {
            val api = ServerApi(home, code)
            if (api.isAwake()) return api to "home"
        }
        if (code.isEmpty()) return null
        tunnelUrl?.let { u ->
            val api = ServerApi(u, code)
            if (api.isAwake()) return api to "internet"
        }
        val u = ServerApi.lookupTunnel(code)
        if (u == null) { lastProblem = "noAddress"; return null }
        tunnelUrl = u
        val api = ServerApi(u, code)
        if (api.isAwake()) return api to "internet"
        lastProblem = if (api.healthStatus() == 401) "wrongCode" else "noAnswer"
        return null
    }

    /** Why the last internet attempt failed: "noAddress" (no address posted for this code) or "noAnswer". */
    private var lastProblem: String? = null

    private fun reachError(): String = when {
        remoteCode.isBlank() -> "Can't reach your PC. Is the Chord Reader server window open, and is your phone on the same Wi-Fi? (To use it away from home, add the connection code in Settings.)"
        lastProblem == "noAddress" -> "Can't find your PC on the internet. Is the server window open? Check the connection code in Settings matches the one in the server window."
        lastProblem == "wrongCode" -> "Your PC answered, but the connection code is wrong. Copy the code from the server window into Settings."
        else -> "Found your PC's internet address, but it didn't answer. Look at the server window: it should say \"[OK] Internet test passed\". If not, restart the server."
    }

    private suspend fun connect(onStep: (String) -> Unit): ServerApi {
        onStep("Connecting to the chord server on your PC…")
        val deadline = System.currentTimeMillis() + 40_000L
        while (true) {
            findServer()?.let { return it.first }
            if (System.currentTimeMillis() > deadline) throw IOException(reachError())
            delay(4000)
        }
    }

    /** Wait for a server job to finish, reporting its progress. */
    private suspend fun waitForJob(api: ServerApi, jobId: String, onStep: (String, Float) -> Unit): JSONObject {
        var failures = 0
        while (true) {
            delay(3000)
            val s: JSONObject? = try {
                api.poll(jobId).also { failures = 0 }
            } catch (e: IOException) {
                failures++                      // short network hiccup: just try again
                if (failures > 10) throw e
                null
            }
            if (s == null) continue
            when (s.optString("status")) {
                "done" -> return s.getJSONObject("result")
                "error" -> throw IOException(s.optString("message", "The server could not read this song"))
                else -> onStep(s.optString("message", "Working…"), s.optInt("progress", 0) / 100f)
            }
        }
    }

    private suspend fun analyse(audio: File, mode: String): JSONObject =
        withContext(Dispatchers.IO) {
            val api = connect { step(it, null) }
            step("Uploading the song…", null)
            val jobId = api.submit(audio, mode, quietParts)
            waitForJob(api, jobId) { msg, p -> step(msg, p) }
        }

    // ------------------------------------------------------------ lyrics
    /** Lyrics job state, shown on the song screen. */
    var lyricsTask by mutableStateOf<TaskUi?>(null)
    var lyricsTaskSong by mutableStateOf<String?>(null)
        private set
    var lyricsVersion by mutableIntStateOf(0)
        private set
    private var lyricsJob: Job? = null

    /** Song id whose lyrics just arrived ("Lyrics ready ✓"); the song screen clears it. */
    var lyricsReady by mutableStateOf<String?>(null)
    /** Is the lyrics AI ready on the PC? null = not known yet. */
    var lyricsAi by mutableStateOf<Boolean?>(null)
        private set

    /** Ask the PC (quietly, in the background) whether its lyrics AI can run. */
    fun checkLyricsAi() {
        if (!hasServer) return
        viewModelScope.launch(Dispatchers.IO) {
            val v = findServer()?.first?.lyricsAi()
            if (v != null) withContext(Dispatchers.Main) { lyricsAi = v }
        }
    }

    /**
     * Only runs when the user presses a button (no automatic lookup).
     * source = "db" (lyrics database, fast) or "ai" (AI listens to the singing, slow).
     * query = name to search the database with (default: the song title).
     */
    fun getLyrics(id: String, source: String, query: String? = null) {
        if (lyricsJob?.isActive == true) return
        val meta = store.readMeta(id) ?: return
        val analysisDur = store.readAnalysis(id)?.duration ?: 0.0
        lyricsReady = null
        if (!hasServer) {
            lyricsTaskSong = id
            lyricsTask = TaskUi("", null, "Add your server address in Settings first.")
            return
        }
        val src = if (source == "ai") "ai" else "db"
        val title = query?.trim()?.ifEmpty { null } ?: meta.title
        val model = lyricsModel
        lyricsTaskSong = id
        lyricsTask = TaskUi(if (src == "db") "Looking in the lyrics database…" else "Starting the lyrics AI…", null)
        fun lstep(t: String, p: Float?) = main.post { if (lyricsJob?.isActive == true) lyricsTask = TaskUi(t, p) }
        lyricsJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val api = connect { lstep(it, null) }
                    val file = if (src == "ai") File(store.dir(id), meta.audio) else null
                    if (file != null) lstep("Uploading the song…", null)
                    val jobId = api.submitLyrics(file, title, analysisDur, src, model)
                    val r = waitForJob(api, jobId) { msg, p -> lstep(msg, p) }
                    val a = r.getJSONArray("lines")
                    val lines = List(a.length()) { i ->
                        val o = a.getJSONObject(i)
                        LyricLine(o.optDouble("start"), o.optDouble("end"), o.optString("text"))
                    }.filter { it.text.isNotBlank() }
                    if (lines.isEmpty()) throw IOException("No lyrics were found in this song.")
                    Lyrics(r.optString("source"), r.optString("language"), lines, r.optString("match"))
                        .also { store.writeLyrics(id, it) }
                }
                lyricsVersion++
                lyricsTask = null
                lyricsReady = id
            } catch (e: CancellationException) {
                lyricsTask = null
                throw e
            } catch (e: Throwable) {
                lyricsTask = TaskUi("", null, friendly(e))
            }
        }
    }

    fun cancelLyrics() { lyricsJob?.cancel(); lyricsTask = null }
    fun dismissLyricsTask() { if (lyricsJob?.isActive != true) lyricsTask = null }

    fun saveLyrics(id: String, l: Lyrics) {
        store.writeLyrics(id, l)
        lyricsVersion++
    }

    private fun displayName(uri: Uri): String? = try {
        getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun friendly(e: Throwable): String {
        val name = e.javaClass.simpleName
        return when {
            e is UnknownHostException -> "No internet connection (or the server address is wrong)."
            name.contains("ContentNotAvailable") || name.contains("AgeRestricted") ||
                name.contains("Private") || name.contains("GeographicRestriction") ->
                "This video can't be downloaded (private, age-restricted or blocked in your country)."
            name.contains("ReCaptcha") -> "YouTube asked for a captcha. Wait a few minutes and try again."
            name.contains("Extraction") || name.contains("Parsing") ->
                "Couldn't read this YouTube link. YouTube may have changed something — the app may need an update."
            else -> e.message ?: name
        }
    }

    // ------------------------------------------------------------ saved songs
    fun saveMeta(m: SongMeta) {
        store.writeMeta(m)
        songs = store.list()
    }

    fun deleteSong(id: String) {
        store.delete(id)
        songs = store.list()
    }

    fun testServer() {
        serverCheck = "Checking…"
        viewModelScope.launch {
            val how = withContext(Dispatchers.IO) {
                var found: String? = null
                val deadline = System.currentTimeMillis() + 20_000L
                while (found == null && System.currentTimeMillis() < deadline) {
                    found = findServer()?.second
                    if (found == null) delay(4000)
                }
                found
            }
            serverCheck = when (how) {
                "home" -> "✓ Connected over home Wi-Fi."
                "internet" -> "✓ Connected over the internet."
                else -> "✗ " + reachError()
            }
        }
    }
}
