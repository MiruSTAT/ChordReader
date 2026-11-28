package app.chordreader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.MainViewModel
import app.chordreader.Screen

@Composable
fun SettingsScreen(vm: MainViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.Home }) { Text("← Back", fontSize = 17.sp) }
            Title("Settings")
        }

        Card {
            Text("Server address", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Label("Shown in the Chord Reader server window on your PC, e.g. http://192.168.1.5:7860")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = vm.serverUrl,
                onValueChange = { vm.updateServerUrl(it) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp),
                placeholder = { Text("http://192.168.…:7860") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.testServer() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) { Text("Test connection", fontSize = 16.sp) }
            vm.serverCheck?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, fontSize = 15.sp)
            }
        }

        Card {
            Text("Use it away from home", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Label("Type the connection code shown in the server window on your PC. The app then finds your PC over the internet by itself. Give friends the same code. Your PC must be on with the server window open.")
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = vm.remoteCode,
                onValueChange = { vm.updateRemoteCode(it) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp),
                placeholder = { Text("e.g. k7f3-9q2m-x8dp") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Label("Leave the home address above too: at home the app uses Wi-Fi (faster).")
        }

        Card {
            Text("Lyrics", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Choice(
                selected = vm.lyricsSource == "auto",
                title = "Lyrics database first, then AI",
                desc = "Fast and exact when the song is known. Otherwise the AI listens to the singing.",
                onClick = { vm.updateLyricsSource("auto") }
            )
            Choice(
                selected = vm.lyricsSource == "ai",
                title = "AI only",
                desc = "Always listen to the singing (good for covers and live versions).",
                onClick = { vm.updateLyricsSource("ai") }
            )
            Spacer(Modifier.height(8.dp))
            Text("AI model", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Choice(
                selected = vm.lyricsModel == "large-v3",
                title = "Whisper large-v3 (most accurate)",
                desc = "About 10–20 min per song on your PC.",
                onClick = { vm.updateLyricsModel("large-v3") }
            )
            Choice(
                selected = vm.lyricsModel == "large-v3-turbo",
                title = "Whisper large-v3-turbo (faster)",
                desc = "About 3–6 min per song. Slightly less accurate.",
                onClick = { vm.updateLyricsModel("large-v3-turbo") }
            )
            Spacer(Modifier.height(4.dp))
            Label("The AI must be downloaded once on the PC: double-click download_lyrics_ai.bat in the server folder.")
        }

        Card {
            Text("How to read chords", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Choice(
                selected = vm.mode == "standard",
                title = "Standard (faster)",
                desc = "Reads the full song.",
                onClick = { vm.updateMode("standard") }
            )
            Choice(
                selected = vm.mode == "vocal_removal",
                title = "Vocal removal (slower)",
                desc = "Removes voice and drums first. Try it if chords look wrong.",
                onClick = { vm.updateMode("vocal_removal") }
            )
            Spacer(Modifier.height(10.dp))
            Toggle("Hear quiet parts", "Turns soft parts up before reading chords, so quiet intros and verses get chords too. Real silence stays empty.", vm.quietParts) { vm.updateQuietParts(it) }
        }

        Card {
            Toggle("Simple chords", "Show easy chord names (e.g. G instead of G9/B)", vm.simple) { vm.updateSimple(it) }
            Spacer(Modifier.height(10.dp))
            Toggle("Chord pictures", "Show how to play each chord above the grid", vm.showShapes) { vm.updateShowShapes(it) }
            if (vm.showShapes) {
                Spacer(Modifier.height(6.dp))
                listOf("guitar" to "Guitar", "piano" to "Piano", "both" to "Both").forEach { (v, name) ->
                    Choice(selected = vm.instrument == v, title = name, desc = null) { vm.updateInstrument(v) }
                }
            }
        }

        Card {
            Text("Text size", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            listOf("Normal" to 1.0f, "Large" to 1.15f, "Extra large" to 1.3f).forEach { (name, v) ->
                Choice(selected = vm.textScale == v, title = name, desc = null) { vm.updateTextScale(v) }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, desc: String?, onClick: () -> Unit) {
    // whole row is the tap target; even spacing whether or not there is a description
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, color = Ink)
            if (desc != null) Label(desc)
        }
    }
}

@Composable
private fun Toggle(title: String, desc: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Label(desc)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}
