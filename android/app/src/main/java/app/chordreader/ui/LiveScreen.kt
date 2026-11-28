package app.chordreader.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.chordreader.MainViewModel
import app.chordreader.Screen
import app.chordreader.music.Chords
import app.chordreader.music.LiveAudio
import kotlin.math.abs

private const val KEYBOARD_LOW = 48     // C3: the on-screen piano shows C3..B5 (3 octaves)

@Composable
fun LiveScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var tab by remember { mutableStateOf(0) }       // 0 = tuner, 1 = live chords
    val live = remember { LiveAudio() }
    live.sensitivity = vm.liveSensitivity

    // the microphone only listens while this screen is open
    DisposableEffect(granted) {
        if (granted) live.start()
        onDispose { live.stop() }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.Home }) { Text("← Back", fontSize = 17.sp) }
            Title("Tuner & live chords")
        }
        if (!granted) {
            Card {
                Text("Microphone needed", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Label("The tuner listens through the microphone. Nothing is recorded or sent anywhere.")
                Spacer(Modifier.height(10.dp))
                Button(onClick = { ask.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Allow microphone", fontSize = 17.sp) }
            }
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Tuner", "Live chords").forEachIndexed { i, name ->
                val mod = Modifier.weight(1f).heightIn(min = 52.dp)
                if (tab == i) Button(onClick = { tab = i }, modifier = mod) { Text(name, fontSize = 16.sp, maxLines = 1) }
                else OutlinedButton(onClick = { tab = i }, modifier = mod) { Text(name, fontSize = 16.sp, maxLines = 1) }
            }
        }
        live.error?.let { Text(it, color = ErrorRed, fontSize = 15.sp) }

        Card {
            Label(if (live.calibrating) "Listening to the room noise… keep quiet for a second" else "Sound level")
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(progress = { live.level }, modifier = Modifier.fillMaxWidth().height(6.dp))
            if (!live.calibrating) {
                // the line marks the noise gate: sound must go past it to count
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val x = live.gate * size.width
                    drawLine(ErrorRed, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
                Label("Sound left of the red line is ignored (room noise).")
            }
        }

        if (tab == 0) TunerCard(live) else {
            LiveChordCard(live)
            Card {
                Text("Sensitivity", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("low" to "Low", "medium" to "Medium", "high" to "High").forEach { (v, name) ->
                        val mod = Modifier.weight(1f).heightIn(min = 48.dp)
                        val onClick = { vm.updateLiveSensitivity(v); live.sensitivity = v }
                        if (vm.liveSensitivity == v) Button(onClick = onClick, modifier = mod) { Text(name, maxLines = 1) }
                        else OutlinedButton(onClick = onClick, modifier = mod) { Text(name, maxLines = 1) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Label(when (vm.liveSensitivity) {
                    "low" -> "Only clear, loud chords. Best in a noisy room."
                    "high" -> "Hears soft playing too, but may guess wrong more often."
                    else -> "A balance between the two."
                })
                TextButton(onClick = { live.recheckNoise() }) { Text("Check the room noise again") }
            }
        }
    }
}

@Composable
private fun TunerCard(live: LiveAudio) {
    val hasNote = live.freq > 0f
    val inTune = hasNote && abs(live.cents) < 5f
    Card {
        Text(live.noteName, fontSize = 72.sp, fontWeight = FontWeight.Bold,
            color = if (inTune) Teal else Ink, modifier = Modifier.align(Alignment.CenterHorizontally))
        Label(
            if (hasNote) "%.1f Hz · %+d cents".format(live.freq, live.cents.toInt()) else "Play one note",
            Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(16.dp))
        // needle: centre = in tune, left = too low (flat), right = too high (sharp)
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            val mid = size.width / 2
            val thin = 2.dp.toPx()
            drawLine(Line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), thin)
            for (c in listOf(-50, -25, 0, 25, 50)) {
                val x = mid + c / 50f * (size.width / 2 - 8.dp.toPx())
                drawLine(if (c == 0) Teal else Muted, Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f),
                    if (c == 0) 3.dp.toPx() else thin)
            }
            if (hasNote) {
                val x = mid + live.cents.coerceIn(-50f, 50f) / 50f * (size.width / 2 - 8.dp.toPx())
                drawLine(if (inTune) Teal else ErrorRed, Offset(x, 0f), Offset(x, size.height), 5.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Label("♭ too low")
            Spacer(Modifier.weight(1f))
            Label("too high ♯")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                !hasNote -> "Pluck one string and let it ring."
                inTune -> "✓ In tune"
                live.cents < 0 -> "Tighten a little (go up)"
                else -> "Loosen a little (go down)"
            },
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (inTune) Teal else Ink,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(8.dp))
        Label("Guitar strings: E2 · A2 · D3 · G3 · B3 · E4", Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun LiveChordCard(live: LiveAudio) {
    // fold every heard note into the 3 octaves we draw
    val lit = live.keys.map { m ->
        var k = m - KEYBOARD_LOW
        while (k < 0) k += 12
        while (k >= 36) k -= 12
        k
    }.toSet()
    val names = live.keys.sorted().joinToString("  ") { Chords.SHARP[Chords.mod12(it)] + (it / 12 - 1) }
    Card {
        Label("CHORD")
        Text(live.chord, fontSize = 64.sp, fontWeight = FontWeight.Bold, color = Teal)
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            PianoKeyboard(3, lit, maxWidth, 110.dp)
        }
        Spacer(Modifier.height(6.dp))
        Label(if (names.isNotEmpty()) "Notes heard: $names" else "Play a chord or a few notes")
        Spacer(Modifier.height(10.dp))
        Label("Hearing several notes at once is hard for a phone: overtones can light extra keys and " +
            "quiet notes may be missed. Treat it as a good guess. For whole songs, use Record — the PC is more exact.")
    }
}
