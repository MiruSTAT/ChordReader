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

    fun updateServerUrl(v: String) { serverUrl = v; prefs.serverUrl = v.trim() }
    fun updateMode(v: String) { mode = v; prefs.mode = v }
    fun updateSimple(v: Boolean) { simple = v; prefs.simple = v }
    fun updateShowShapes(v: Boolean) { showShapes = v; prefs.showShapes = v }
    fun updateTextScale(v: Float) { textScale = v; prefs.textScale = v }
    fun updateInstrument(v: String) { instrument = v; prefs.instrument = v }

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
            r.file to r.title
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
                if (AudioExtract.extractAudio(ctx, uri, out)) return@runNewSong out to title
            }
            val ext = name.substringAfterLast('.', "audio").take(5).lowercase()
            val out = File(dir, "audio.$ext")
            ctx.contentResolver.openInputStream(uri).use { input ->
                if (input == null) throw IOException("Could not open that file")
                out.outputStream().use { input.copyTo(it) }
            }
            out to title
        }
    }

    /** A finished microphone recording -> new song. The temp file is moved into the song folder. */
    fun startRecording(rec: File, title: String) {
        runNewSong("recording") { dir ->
            val out = File(dir, "audio.m4a")
            if (!rec.renameTo(out)) { rec.copyTo(out, overwrite = true); rec.delete() }
            out to title
        }
        screen = Screen.Home
    }

    private fun runNewSong(source: String, getAudio: suspend (File) -> Pair<File, String>) {
        if (busy) return
        val base = serverUrl.trim()
        if (!base.startsWith("http")) {
            task = TaskUi("", null, "Add your server address in Settings first.")
            return
        }
        val id = System.currentTimeMillis().toString()
        val dir = store.newDir(id)
        val chosenMode = mode
        task = TaskUi("Starting…", null)
        job = viewModelScope.launch {
            try {
                val (audio, title) = withContext(Dispatchers.IO) { getAudio(dir) }
                val result = analyse(base, audio, chosenMode)
                withContext(Dispatchers.IO) {
                    store.writeAnalysis(id, result)
                    store.writeMeta(
                        SongMeta(
                            id = id, title = title, source = source, audio = audio.name,
                            created = System.currentTimeMillis(),
                            key = result.optString("key", ""), bpm = result.optDouble("bpm", 0.0)
                        )
                    )
                }
                songs = store.list()
                task = null
                screen = Screen.Song(id)
            } catch (e: CancellationException) {
                dir.deleteRecursively()
                throw e
            } catch (e: Throwable) {
                dir.deleteRecursively()
                task = TaskUi("", null, friendly(e))
            }
        }
    }

    /** Analyse a saved song again (e.g. with vocal removal). Edits are cleared because beats change. */
    fun reanalyse(id: String, newMode: String) {
        if (busy) return
        val meta = store.readMeta(id) ?: return
        val base = serverUrl.trim()
        if (!base.startsWith("http")) {
            task = TaskUi("", null, "Add your server address in Settings first.")
            return
        }
        task = TaskUi("Starting…", null)
        screen = Screen.Home
        job = viewModelScope.launch {
            try {
                val result = analyse(base, File(store.dir(id), meta.audio), newMode)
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

    private suspend fun analyse(base: String, audio: File, mode: String): JSONObject =
        withContext(Dispatchers.IO) {
            val api = ServerApi(base)
            step("Connecting to the chord server on your PC…", null)
            val wakeDeadline = System.currentTimeMillis() + 30_000L
            while (!api.isAwake()) {
                if (System.currentTimeMillis() > wakeDeadline)
                    throw IOException("Can't reach your PC. Is the Chord Reader server window open, and is your phone on the same Wi-Fi?")
                delay(5000)
            }
            step("Uploading the song…", null)
            val jobId = api.submit(audio, mode)
            var result: JSONObject? = null
            var failures = 0
            while (result == null) {
                delay(3000)
                var s: JSONObject? = null
                try {
                    s = api.poll(jobId)
                    failures = 0
                } catch (e: IOException) {
                    failures++                      // short network hiccup: just try again
                    if (failures > 10) throw e
                }
                if (s == null) continue
                when (s.optString("status")) {
                    "done" -> result = s.getJSONObject("result")
                    "error" -> throw IOException(s.optString("message", "The server could not read this song"))
                    else -> step(s.optString("message", "Working…"), s.optInt("progress", 0) / 100f)
                }
            }
            result!!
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
        val base = serverUrl.trim()
        serverCheck = "Checking…"
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val api = ServerApi(base)
                var awake = false
                val deadline = System.currentTimeMillis() + 15_000L
                while (!awake && System.currentTimeMillis() < deadline) {
                    awake = api.isAwake()
                    if (!awake) delay(5000)
                }
                awake
            }
            serverCheck = if (ok) "✓ Connected! The server is working." else "✗ Couldn't reach your PC. Check the address, that the server window is open, and that the phone is on the same Wi-Fi."
        }
    }
}
