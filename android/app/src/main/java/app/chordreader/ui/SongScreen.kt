package app.chordreader.ui

import android.app.Activity
import android.content.ContextWrapper
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import app.chordreader.export.ExportSong
import app.chordreader.export.Exporter
import app.chordreader.export.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.MainViewModel
import app.chordreader.Screen
import app.chordreader.data.Analysis
import app.chordreader.data.Lyrics
import app.chordreader.data.SongMeta
import app.chordreader.music.Chords
import kotlinx.coroutines.delay
import java.io.File

/** Wraps Android's MediaPlayer so the screen can safely ask "where are we?" */
class PlayerHolder(path: String) {
    val mp = MediaPlayer()
    var prepared by mutableStateOf(false)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var released = false

    init {
        try {
            mp.setDataSource(path)
            mp.setOnPreparedListener { p ->
                durationMs = p.duration
                prepared = true
            }
            mp.setOnErrorListener { _, _, _ ->
                error = "This audio can't be played on this phone."
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            error = "Couldn't open the audio file."
        }
    }

    fun isPlaying(): Boolean = !released && prepared && try { mp.isPlaying } catch (e: Exception) { false }
    fun position(): Int = if (!released && prepared) try { mp.currentPosition } catch (e: Exception) { 0 } else 0
    fun release() {
        released = true
        prepared = false
        try { mp.release() } catch (e: Exception) { }
    }
}

/** One row of the grid = one bar. cells hold beat numbers (-1 = empty box). */
data class BarLine(val bar: Int, val cells: List<Int>)

fun buildBars(a: Analysis): List<BarLine> {
    val n = a.beats.size
    if (n == 0) return emptyList()
    val perBar = a.beatsPerBar.coerceIn(2, 6)
    val starts = a.barStarts.filter { it in 0 until n }.distinct().sorted().toMutableList()
    if (starts.isEmpty() || starts[0] != 0) starts.add(0, 0)
    val out = ArrayList<BarLine>()
    for (k in starts.indices) {
        val s = starts[k]
        val e = if (k + 1 < starts.size) starts[k + 1] else n
        var i = s
        while (i < e) {
            val cells = (i until minOf(i + perBar, e)).toMutableList()
            while (cells.size < perBar) cells.add(-1)
            out.add(BarLine(out.size + 1, cells))
            i += perBar
        }
    }
    return out
}

/** Which beat is playing at time t (seconds)? Binary search. -1 = before the first beat. */
fun beatIndexAt(beats: DoubleArray, t: Double): Int {
    if (beats.isEmpty() || t < beats[0]) return -1
    var lo = 0
    var hi = beats.size - 1
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (beats[mid] <= t) lo = mid else hi = mid - 1
    }
    return lo
}

private fun fmt(ms: Int): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun SongScreen(vm: MainViewModel, id: String) {
    var meta by remember(id) { mutableStateOf(vm.store.readMeta(id)) }
    val analysis = remember(id, vm.analysisVersion) { vm.store.readAnalysis(id) }
    val m = meta
    if (m == null || analysis == null || analysis.beats.isEmpty()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { vm.screen = Screen.Home }) { Text("← Back", fontSize = 17.sp) }
            if (m != null && analysis == null) {
                // audio kept after a failed try: offer to read the chords again
                Text(m.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("The chords of this song haven't been read yet.", fontSize = 17.sp)
                Button(onClick = { vm.reanalyse(id, vm.mode) }, enabled = !vm.working,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Read chords", fontSize = 17.sp) }
            } else {
                Text("This song could not be opened.", fontSize = 18.sp)
            }
        }
        return
    }

    val holder = remember(id) { PlayerHolder(File(vm.store.dir(id), m.audio).absolutePath) }
    DisposableEffect(holder) { onDispose { holder.release() } }

    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableIntStateOf(0) }
    var dragPos by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var follow by remember { mutableStateOf(true) }
    var editMode by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var editBeat by remember { mutableStateOf<Int?>(null) }
    val lyrics = remember(id, vm.lyricsVersion) { vm.store.readLyrics(id) }
    // what the middle of the screen shows: "chords" (grid), "lyrics", or "book" (chords above the words)
    var view by remember(id) { mutableStateOf(if (lyrics != null) "book" else "chords") }
    var editLine by remember { mutableStateOf<Int?>(null) }
    var searchDialog by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    // chord pictures: hidden automatically on the lyrics tabs when the screen is short / text is big
    var picsChoice by remember(id) { mutableStateOf<Boolean?>(null) }
    val screenH = LocalConfiguration.current.screenHeightDp
    val shortScreen = screenH < 700 || vm.textScale > 1.0f
    val showPics = picsChoice ?: (vm.showShapes && !(view != "chords" && shortScreen))

    LaunchedEffect(id) { vm.checkLyricsAi() }

    // ---------------- full screen: hide the phone's bars, keep the screen on, Back leaves full screen first
    var full by remember(id) { mutableStateOf(false) }
    val rootView = LocalView.current
    DisposableEffect(full) {
        val act = generateSequence(rootView.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
        val ctl = act?.let { WindowCompat.getInsetsController(it.window, rootView) }
        if (full) {
            ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl?.hide(WindowInsetsCompat.Type.systemBars())
        }
        rootView.keepScreenOn = full
        onDispose {
            ctl?.show(WindowInsetsCompat.Type.systemBars())
            rootView.keepScreenOn = false
        }
    }
    BackHandler(enabled = full) { full = false }
    // lyrics just arrived: show them as a songbook
    LaunchedEffect(vm.lyricsReady) {
        if (vm.lyricsReady == id) {
            view = "book"
            delay(5000)
            if (vm.lyricsReady == id) vm.lyricsReady = null
        }
    }

    // Ask the player for the time 25x per second -> chord grid follows the music
    LaunchedEffect(holder) {
        while (true) {
            posMs = holder.position()
            if (playing && !holder.isPlaying()) playing = false
            delay(40)
        }
    }

    fun applySpeed() {
        try { holder.mp.playbackParams = holder.mp.playbackParams.setSpeed(speed) } catch (e: Exception) { }
    }

    fun togglePlay() {
        if (!holder.prepared) return
        if (holder.isPlaying()) {
            holder.mp.pause()
            playing = false
        } else {
            holder.mp.start()
            if (speed != 1f) applySpeed()   // (setting speed while paused would auto-start on some phones)
            playing = true
        }
    }

    fun seekTo(ms: Int) {
        if (!holder.prepared) return
        val target = ms.coerceIn(0, maxOf(0, holder.durationMs - 100))
        holder.mp.seekTo(target)
        posMs = target
    }

    fun updateMeta(n: SongMeta) {
        meta = n
        vm.saveMeta(n)
    }

    // ---------------- chord names after transpose / capo
    val shift = m.transpose - m.capo
    val origKey = remember(analysis) { Chords.parseKey(analysis.key) }
    val soundKey = origKey?.let { Chords.shiftKey(it, m.transpose) }
    val shapeKey = origKey?.let { Chords.shiftKey(it, shift) }
    val flats = shapeKey?.let { Chords.usesFlats(it) } ?: false
    val origFlats = origKey?.let { Chords.usesFlats(it) } ?: false
    val simple = vm.simple
    val labels: List<String> = remember(analysis, m.edits, shift, flats, simple) {
        List(analysis.beatChords.size) { i ->
            Chords.render(m.edits[i] ?: analysis.beatChords[i], shift, flats, simple)
        }
    }
    val bars = remember(analysis) { buildBars(analysis) }
    val barOfBeat = remember(bars) {
        IntArray(analysis.beats.size).also { arr ->
            bars.forEachIndexed { r, b -> b.cells.forEach { c -> if (c >= 0) arr[c] = r } }
        }
    }
    val uniqueChords = remember(labels) { labels.filter { it != "N.C." }.distinct() }
    // piano: chords as they sound (transpose only, no capo)
    val soundFlats = soundKey?.let { Chords.usesFlats(it) } ?: false
    val pianoLabels: List<String> = remember(analysis, m.edits, m.transpose, soundFlats, simple) {
        List(analysis.beatChords.size) { i ->
            Chords.render(m.edits[i] ?: analysis.beatChords[i], m.transpose, soundFlats, simple)
        }
    }
    val pianoChords = remember(pianoLabels) { pianoLabels.filter { it != "N.C." }.distinct() }

    // If the phone's player reports a different song length than the server measured
    // (happens with some VBR/webm files), stretch the clock so the grid doesn't drift late in the song.
    val timeScale = remember(holder.durationMs, analysis.duration) {
        val phone = holder.durationMs / 1000.0
        val server = analysis.duration
        if (phone > 1 && server > 1 && kotlin.math.abs(phone - server) > 0.5 &&
            kotlin.math.abs(phone - server) / server > 0.005 && kotlin.math.abs(phone - server) / server < 0.2
        ) server / phone else 1.0
    }
    val cur = beatIndexAt(analysis.beats, posMs / 1000.0 * timeScale)
    val curBar = if (cur >= 0) barOfBeat[cur] else -1
    val nowLabel = if (cur >= 0) labels[cur] else "—"
    val nowPiano = if (cur >= 0) pianoLabels[cur] else "—"
    var nextIdx = if (cur < 0) 0 else cur + 1
    if (cur >= 0) {
        while (nextIdx < labels.size && labels[nextIdx] == labels[cur]) nextIdx++
    }
    val nextLabel = if (nextIdx < labels.size) labels[nextIdx] else ""
    val beatsUntil = nextIdx - cur

    val listState = rememberLazyListState()
    LaunchedEffect(curBar, follow) {
        if (follow && curBar >= 0) listState.animateScrollToItem((curBar - 1).coerceAtLeast(0))
    }

    val keyText = soundKey?.let { Chords.keyName(it) } ?: analysis.key
    Column(Modifier.fillMaxSize()) {
        if (full) {
            // ---------------- full screen strip: NOW / NEXT, play, exit
            Row(
                Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(nowLabel, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Teal, maxLines = 1)
                Spacer(Modifier.width(12.dp))
                Text(if (nextLabel.isNotEmpty()) "→ $nextLabel" else "", fontSize = 20.sp, color = Muted,
                    maxLines = 1, modifier = Modifier.weight(1f))
                Button(onClick = { togglePlay() }, enabled = holder.prepared, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(if (playing) "Pause" else "Play", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = { full = false }) { Text("✕ Exit", fontSize = 16.sp) }
            }
        }
        if (!full) {
        // ---------------- header
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.Home }) { Text("← Back", fontSize = 17.sp) }
            Text(m.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        val capoText = if (m.capo > 0) " · Capo ${m.capo}" else ""
        Label("Key $keyText · ${analysis.bpm.toInt()} BPM$capoText", Modifier.padding(start = 16.dp))
        Spacer(Modifier.height(8.dp))

        // ---------------- NOW / NEXT
        Row(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .background(CardWhite, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f)) {
                Label("NOW")
                Text(nowLabel, fontSize = 50.sp, fontWeight = FontWeight.Bold, color = Teal, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                Label(if (nextLabel.isNotEmpty()) "NEXT · in $beatsUntil beat${if (beatsUntil == 1) "" else "s"}" else "NEXT")
                Text(nextLabel, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = Muted, maxLines = 1)
            }
        }

        }

        // ---------------- lyrics progress / result, visible in every tab
        LyricsStatusBar(vm, id)

        // ---------------- chord pictures (guitar and/or piano) for every chord in the song
        if (!full && showPics && uniqueChords.isNotEmpty()) {
            val inst = vm.instrument
            Spacer(Modifier.height(8.dp))
            LazyRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
            ) {
                if (inst == "guitar" || inst == "both") {
                    items(uniqueChords, key = { "g$it" }) { c -> ChordDiagram(c, highlight = c == nowLabel) }
                }
                if (inst == "piano" || inst == "both") {
                    // piano ignores the capo: it shows the chords as they sound
                    items(pianoChords, key = { "p$it" }) { c -> PianoDiagram(c, highlight = c == nowPiano) }
                }
            }
        }

        holder.error?.let {
            Text(it, color = ErrorRed, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
        }
        if (editMode) {
            Text("Edit mode: tap a box to change its chord", color = Teal, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
        }

        // ---------------- Chords / Lyrics / Both
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("chords" to "Chords", "lyrics" to "Lyrics", "book" to "Songbook").forEach { (v, name) ->
                val mod = Modifier.weight(1f).heightIn(min = 44.dp)
                if (view == v) Button(onClick = { view = v }, modifier = mod) { Text(name, fontSize = 15.sp) }
                else OutlinedButton(onClick = { view = v }, modifier = mod) { Text(name, fontSize = 15.sp) }
            }
            if (!full) {
                OutlinedButton(onClick = { full = true }, modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)) {
                    FullScreenIcon()
                }
            }
        }

        // ---------------- chord grid (one row = one bar)
        if (view == "chords") {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                itemsIndexed(bars) { _, bar ->
                    BarRow(bar, labels, cur) { i ->
                        if (editMode) editBeat = i else seekTo((analysis.beats[i] * 1000 / timeScale).toInt())
                    }
                }
            }
        }

        // ---------------- lyrics (current line highlighted, tap a line to edit / jump)
        if (!full && view != "chords" && lyrics != null) {
            LyricsSourceBar(vm, lyrics, onAi = { vm.getLyrics(id, "ai") }, onSearch = { searchDialog = true })
        }
        if (view == "book" && lyrics != null) {
            SongbookPane(
                lyrics = lyrics, beats = analysis.beats, labels = labels, duration = analysis.duration,
                tSong = posMs / 1000.0 * timeScale, follow = follow, onTapLine = { editLine = it },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        } else if (view != "chords") {
            LyricsPane(
                vm = vm, id = id, lyrics = lyrics, tSong = posMs / 1000.0 * timeScale, follow = follow,
                onTapLine = { editLine = it }, onSearch = { searchDialog = true },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }

        // ---------------- player controls (hidden in full screen)
        if (!full) Column(
            Modifier
                .fillMaxWidth()
                .background(CardWhite, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            val total = maxOf(1, if (holder.durationMs > 0) holder.durationMs else (analysis.duration * 1000).toInt())
            Slider(
                value = (dragPos ?: posMs.toFloat()).coerceIn(0f, total.toFloat()),
                onValueChange = { dragPos = it },
                onValueChangeFinished = {
                    dragPos?.let { seekTo(it.toInt()) }
                    dragPos = null
                },
                valueRange = 0f..total.toFloat()
            )
            Row {
                Label(fmt(posMs))
                Spacer(Modifier.weight(1f))
                Label(fmt(total))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { seekTo(posMs - 5000) }, modifier = Modifier.heightIn(min = 52.dp)) {
                    Text("−5s", fontSize = 16.sp)
                }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { togglePlay() }, enabled = holder.prepared,
                    modifier = Modifier.heightIn(min = 60.dp).widthIn(min = 140.dp)) {
                    Text(if (playing) "Pause" else "Play", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { seekTo(posMs + 5000) }, modifier = Modifier.heightIn(min = 52.dp)) {
                    Text("+5s", fontSize = 16.sp)
                }
            }
            TextButton(onClick = { showOptions = !showOptions }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (showOptions) "Hide options ▲" else "More options ▼", fontSize = 16.sp)
            }
            if (showOptions) {
                Column(
                    // at most 40% of the screen, so the chords/lyrics above keep some room at big text sizes
                    Modifier.fillMaxWidth().heightIn(max = (screenH * 0.4f).dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Stepper("Transpose", (if (m.transpose > 0) "+" else "") + m.transpose + "  (key $keyText)",
                        onMinus = { updateMeta(m.copy(transpose = (m.transpose - 1).coerceIn(-11, 11))) },
                        onPlus = { updateMeta(m.copy(transpose = (m.transpose + 1).coerceIn(-11, 11))) })
                    Stepper("Capo", if (m.capo == 0) "none" else "fret ${m.capo}",
                        onMinus = { updateMeta(m.copy(capo = (m.capo - 1).coerceIn(0, 11))) },
                        onPlus = { updateMeta(m.copy(capo = (m.capo + 1).coerceIn(0, 11))) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Speed", fontSize = 17.sp, modifier = Modifier.width(90.dp))
                        listOf(0.5f, 0.75f, 1f).forEach { s ->
                            val text = if (s == 1f) "1×" else "$s×"
                            val onClick: () -> Unit = {
                                speed = s
                                if (playing) applySpeed()
                            }
                            if (speed == s) Button(onClick = onClick) { Text(text) }
                            else OutlinedButton(onClick = onClick) { Text(text) }
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                    SwitchRow("Follow the song (auto-scroll)", follow) { follow = it }
                    SwitchRow("Show chord pictures", showPics) { picsChoice = it }
                    SwitchRow("Edit chords", editMode) { editMode = it }
                    val other = if (analysis.mode == "standard") "vocal_removal" else "standard"
                    OutlinedButton(onClick = { vm.reanalyse(id, other) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (other == "vocal_removal") "Read again with vocal removal" else "Read again in standard mode")
                    }
                    Label("Read with: " + if (analysis.mode == "standard") "standard" else "vocal removal")
                    Button(onClick = { exportOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export: PDF / picture / Word")
                    }
                    if (lyrics != null) {
                        Label("Get the lyrics again:")
                        OutlinedButton(onClick = { searchDialog = true }, enabled = !lyricsWorking(vm),
                            modifier = Modifier.fillMaxWidth()) { Text("Find in lyrics database") }
                        OutlinedButton(onClick = { vm.getLyrics(id, "ai") }, enabled = !lyricsWorking(vm) && vm.lyricsAi != false,
                            modifier = Modifier.fillMaxWidth()) { Text("AI listens to the singing") }
                        if (vm.lyricsAi == false) Label(AI_MISSING)
                    }
                }
            }
        }
    }

    // ---------------- export (made on the phone, then the Share menu opens)
    if (exportOpen) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        var format by remember { mutableStateOf("pdf") }
        var pics by remember { mutableStateOf(vm.showShapes) }
        var busy by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!busy) exportOpen = false },
            title = { Text("Export") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Label(if (lyrics != null) "Songbook: chords above the words." else "Chord chart (no lyrics yet).")
                    Spacer(Modifier.height(6.dp))
                    listOf("pdf" to "PDF (A4, for printing)", "png" to "Picture (one image per page)",
                        "docx" to "Word (.docx, you can edit it)").forEach { (v, name) ->
                        Row(Modifier.fillMaxWidth().clickable { format = v }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = format == v, onClick = { format = v })
                            Text(name, fontSize = 16.sp)
                        }
                    }
                    SwitchRow("Include chord pictures", pics) { pics = it }
                    if (pics) Label("Uses your Settings choice: " + vm.instrument)
                    if (busy) { Spacer(Modifier.height(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    err?.let { Text(it, color = ErrorRed, fontSize = 14.sp) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true; err = null
                    val song = ExportSong(
                        title = m.title,
                        info = buildString {
                            append("Key $keyText · ${analysis.bpm.toInt()} BPM")
                            if (m.capo > 0) append(" · Capo ${m.capo}")
                            if (m.transpose != 0) append(" · Transpose ${if (m.transpose > 0) "+" else ""}${m.transpose}")
                        },
                        parts = exportParts(lyrics, analysis, labels, bars),
                        guitar = uniqueChords, piano = pianoChords,
                    )
                    val inst = vm.instrument
                    scope.launch {
                        try {
                            val files = withContext(Dispatchers.IO) {
                                when (format) {
                                    "png" -> Exporter.png(ctx, song, pics, inst)
                                    "docx" -> Exporter.docx(ctx, song, pics, inst)
                                    else -> Exporter.pdf(ctx, song, pics, inst)
                                }
                            }
                            Exporter.share(ctx, files, when (format) {
                                "png" -> "image/png"
                                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                else -> "application/pdf"
                            })
                            exportOpen = false
                        } catch (e: Throwable) {
                            err = "Couldn't make the file: ${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Export & share", fontSize = 17.sp) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { exportOpen = false }) { Text("Cancel") } }
        )
    }

    // ---------------- search the lyrics database with a name the user can change
    if (searchDialog) {
        var q by remember { mutableStateOf(m.title) }
        AlertDialog(
            onDismissRequest = { searchDialog = false },
            title = { Text("Find in lyrics database") },
            text = {
                Column {
                    Label("Song name, best as \"Singer - Song\". Remove extra words if it isn't found.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = q, onValueChange = { q = it }, textStyle = TextStyle(fontSize = 18.sp))
                }
            },
            confirmButton = {
                TextButton(enabled = q.isNotBlank(), onClick = {
                    vm.getLyrics(id, "db", q)
                    searchDialog = false
                }) { Text("Search", fontSize = 17.sp) }
            },
            dismissButton = { TextButton(onClick = { searchDialog = false }) { Text("Cancel") } }
        )
    }

    // ---------------- edit one lyrics line
    val el = editLine
    if (el != null && lyrics != null && el in lyrics.lines.indices) {
        val line = lyrics.lines[el]
        var text by remember(el) { mutableStateOf(line.text) }
        val secNow = remember(lyrics, el) { sectionLabels(lyrics, analysis.beats)[el] ?: "" }
        var sec by remember(el, secNow) { mutableStateOf(secNow) }
        AlertDialog(
            onDismissRequest = { editLine = null },
            title = { Text("Lyrics line") },
            text = {
                Column {
                    Label("Fix the words, or play the song from this line.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = text, onValueChange = { text = it },
                        textStyle = TextStyle(fontSize = 18.sp))
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = sec, onValueChange = { sec = it }, singleLine = true,
                        label = { Text("Section name above this line") },
                        placeholder = { Text("e.g. Verse 1, Chorus, Bridge (empty = none)") },
                        textStyle = TextStyle(fontSize = 17.sp))
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        seekTo((line.start * 1000 / timeScale).toInt())
                        if (!holder.isPlaying()) togglePlay()
                        editLine = null
                    }) { Text("▶  Play from here") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val lines = lyrics.lines.toMutableList()
                    val t = text.trim()
                    // changed words: the AI word timings no longer fit -> fall back to the estimate
                    lines[el] = if (t == line.text) line else line.copy(text = t, words = emptyList())
                    val secs = lyrics.sections.toMutableMap()
                    val auto = autoSections(lyrics, analysis.beats)[el] ?: ""
                    val wanted = sec.trim()
                    if (wanted == auto) secs.remove(el) else secs[el] = wanted   // "" = no label here
                    vm.saveLyrics(id, lyrics.copy(lines = lines, sections = secs))
                    editLine = null
                }) { Text("Save", fontSize = 17.sp) }
            },
            dismissButton = { TextButton(onClick = { editLine = null }) { Text("Cancel") } }
        )
    }

    // ---------------- edit one chord
    val eb = editBeat
    if (eb != null) {
        var text by remember(eb) { mutableStateOf(labels[eb]) }
        val ok = Chords.isValid(text)
        AlertDialog(
            onDismissRequest = { editBeat = null },
            title = { Text("Change chord") },
            text = {
                Column {
                    Label("Type a chord like G, Am, D7, F#m — or N.C. for no chord.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true,
                        textStyle = TextStyle(fontSize = 22.sp))
                    if (!ok) Text("That isn't a chord name I know", color = ErrorRed, fontSize = 14.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = ok, onClick = {
                    val t = text.trim()
                    // store in the ORIGINAL key so transpose still works later
                    val orig = if (t == "N" || t == "N.C.") "N" else Chords.render(t, -shift, origFlats, false)
                    updateMeta(m.copy(edits = m.edits + (eb to orig)))
                    editBeat = null
                }) { Text("Save", fontSize = 17.sp) }
            },
            dismissButton = {
                Row {
                    if (m.edits.containsKey(eb)) {
                        TextButton(onClick = {
                            updateMeta(m.copy(edits = m.edits - eb))
                            editBeat = null
                        }) { Text("Undo edit") }
                    }
                    TextButton(onClick = { editBeat = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun BarRow(bar: BarLine, labels: List<String>, cur: Int, onTap: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${bar.bar}", fontSize = 12.sp, color = Muted, modifier = Modifier.width(28.dp))
        bar.cells.forEachIndexed { k, i ->
            val isCur = i >= 0 && i == cur
            val bg = when {
                isCur -> Teal
                i >= 0 -> CardWhite
                else -> Color.Transparent
            }
            val base = Modifier
                .weight(1f)
                .height(58.dp)
                .padding(2.dp)
                .background(bg, RoundedCornerShape(10.dp))
            Box(if (i >= 0) base.clickable { onTap(i) } else base, contentAlignment = Alignment.Center) {
                if (i >= 0) {
                    val lab = labels[i]
                    val changed = i == 0 || labels[i - 1] != lab
                    // show the chord where it changes; repeat it faintly at the start of a bar
                    val text = if (changed || k == 0) lab else ""
                    Text(
                        text,
                        fontSize = 19.sp,
                        fontWeight = if (changed) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isCur -> Color.White
                            changed -> Ink
                            else -> Color(0xFFB0B5BB)
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun Stepper(title: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, modifier = Modifier.width(90.dp))
        OutlinedButton(onClick = onMinus) { Text("−", fontSize = 20.sp) }
        Text(value, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        OutlinedButton(onClick = onPlus) { Text("+", fontSize = 20.sp) }
    }
}

@Composable
private fun SwitchRow(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(title, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

/** Which lyrics line is playing at time t (seconds)? -1 = none yet. */
private fun lineIndexAt(l: Lyrics, t: Double): Int {
    var idx = -1
    for (i in l.lines.indices) {
        if (l.lines[i].start <= t) idx = i else break
    }
    return idx
}

private const val AI_MISSING = "The lyrics AI isn't set up yet: on the PC double-click set_groq_key.bat in the server folder and paste a free key from console.groq.com."

private fun lyricsWorking(vm: MainViewModel) = vm.lyricsTask.let { it != null && it.error == null }

/** Thin bar under NOW/NEXT: lyrics step + % + Cancel, the error, or "Lyrics ready ✓". */
@Composable
private fun LyricsStatusBar(vm: MainViewModel, id: String) {
    val task = if (vm.lyricsTaskSong == id) vm.lyricsTask else null
    if (task == null && vm.lyricsReady != id) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        when {
            task == null -> Text("Lyrics ready ✓", fontSize = 15.sp, color = Teal, fontWeight = FontWeight.SemiBold)
            task.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(task.error, fontSize = 14.sp, color = ErrorRed, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.dismissLyricsTask() }) { Text("OK") }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pct = task.progress?.let { " · ${(it * 100).toInt()}%" } ?: ""
                    Text("Lyrics: ${task.step}$pct", fontSize = 14.sp, color = Muted, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.cancelLyrics() }) { Text("Cancel") }
                }
                val p = task.progress
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(4.dp))
            }
        }
    }
}

/** Where the lyrics came from; for the database also "wrong song?" choices. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricsSourceBar(vm: MainViewModel, lyrics: Lyrics, onAi: () -> Unit, onSearch: () -> Unit) {
    if (lyrics.source != "lrclib") return
    val busy = lyricsWorking(vm)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("From database: " + lyrics.match.ifBlank { "lyrics database" }, fontSize = 14.sp, color = Muted,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onAi, enabled = !busy && vm.lyricsAi != false) { Text("Wrong song? Let the AI listen instead") }
            TextButton(onClick = onSearch, enabled = !busy) { Text("Search again") }
        }
    }
}

@Composable
private fun LyricsPane(
    vm: MainViewModel, id: String, lyrics: Lyrics?, tSong: Double, follow: Boolean,
    onTapLine: (Int) -> Unit, onSearch: () -> Unit, modifier: Modifier
) {
    if (lyrics == null) {
        // scrolls, and the buttons come first, so nothing is cut off at big text sizes
        val busy = lyricsWorking(vm)
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
            Card {
                Button(onClick = { vm.getLyrics(id, "db") }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Find in lyrics database", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { vm.getLyrics(id, "ai") }, enabled = !busy && vm.lyricsAi != false,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("AI listens to the singing", fontSize = 17.sp)
                }
                if (vm.lyricsAi == false) {
                    Spacer(Modifier.height(4.dp))
                    Label(AI_MISSING)
                }
                TextButton(onClick = onSearch, enabled = !busy) { Text("Search the database with another name") }
                Spacer(Modifier.height(6.dp))
                Text("No lyrics yet", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Label("Database: fast and exact when the song is known. AI: listens to the singing (online with Groq, a few minutes) and places chords on the exact words — good for covers and songs that aren't in the database.")
            }
        }
        return
    }
    Column(modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        val cur = lineIndexAt(lyrics, tSong)
        val state = rememberLazyListState()
        LaunchedEffect(cur, follow) {
            if (follow && cur >= 0) state.animateScrollToItem((cur - 1).coerceAtLeast(0))
        }
        LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(lyrics.lines) { i, line ->
                val isCur = i == cur && tSong <= line.end + 1.5
                Text(
                    line.text,
                    fontSize = if (isCur) 20.sp else 18.sp,
                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                    color = if (isCur) Color.White else if (i < cur) Muted else Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .background(if (isCur) Teal else Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable { onTapLine(i) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        Label(
            when (lyrics.source) {
                "lrclib" -> "Lyrics from LRCLIB · tap a line to edit"
                "whisper" -> "Lyrics by AI (Whisper) · tap a line to fix it"
                else -> "Tap a line to edit"
            }
        )
    }
}

/** Four corner brackets = "full screen" (drawn, so it shows on every phone). */
@Composable
private fun FullScreenIcon() {
    androidx.compose.foundation.Canvas(Modifier.width(20.dp).height(20.dp)) {
        val w = size.width
        val k = w * 0.32f
        val st = w * 0.11f
        val c = Teal
        fun l(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(c, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), st)
        l(0f, 0f, k, 0f); l(0f, 0f, 0f, k)
        l(w, 0f, w - k, 0f); l(w, 0f, w, k)
        l(0f, w, k, w); l(0f, w, 0f, w - k)
        l(w, w, w - k, w); l(w, w, w, w - k)
    }
}

/** What to export: the songbook when there are lyrics, else the chord chart (as shown on screen). */
private fun exportParts(lyrics: Lyrics?, a: Analysis, labels: List<String>, bars: List<BarLine>): List<Part> {
    if (lyrics != null && lyrics.lines.isNotEmpty()) {
        return buildSongbook(lyrics, a.beats, labels, a.duration).flatMap { r ->
            if (r.line < 0) listOf(Part.Label(r.label), Part.Chords(r.words.map { it.chord }))
            else (if (r.label.isNotEmpty()) listOf(Part.Label(r.label)) else emptyList()) +
                listOf(Part.Words(r.words.map { it.chord to it.word }))
        }
    }
    return listOf(Part.Bars(bars.map { b ->
        b.cells.mapIndexed { k, i ->
            if (i < 0 || i >= labels.size) null
            else if (i == 0 || k == 0 || labels[i - 1] != labels[i]) labels[i] else ""
        }
    }))
}
