package app.chordreader.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.MainViewModel
import app.chordreader.Screen
import app.chordreader.data.SongMeta
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(vm: MainViewModel) {
    var link by remember { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<SongMeta?>(null) }
    val clipboard = LocalClipboardManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.startFile(uri)
    }

    // Shared from the YouTube app -> fill in the link and start right away
    LaunchedEffect(vm.sharedLink) {
        val s = vm.sharedLink
        if (s != null) {
            link = s
            vm.sharedLink = null
            vm.startYouTube(s)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Title("Chord Reader", Modifier.weight(1f))
                TextButton(onClick = { vm.screen = Screen.Settings }) { Text("Settings", fontSize = 17.sp) }
            }
        }

        if (!vm.hasServer) {
            item {
                Card(Modifier.clickable { vm.screen = Screen.Settings }) {
                    Text("👋 First step", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Tap here and add your server address in Settings.", fontSize = 16.sp)
                }
            }
        }

        item {
            Card {
                Text("Get chords", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text("Paste a YouTube link") },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 17.sp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { clipboard.getText()?.text?.let { link = it.trim() } },
                        modifier = Modifier.heightIn(min = 52.dp)
                    ) { Text("Paste", fontSize = 17.sp) }
                    Button(
                        onClick = { vm.startYouTube(link) },
                        enabled = !vm.working,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                    ) { Text("Get chords", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.height(14.dp))
                Label("or")
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("audio/*", "video/*")) },
                    enabled = !vm.working,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text("Choose a song or video from my phone", fontSize = 16.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 4.dp))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { vm.screen = Screen.Record },
                    enabled = !vm.working,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) { Text("🎙  Record with the microphone", fontSize = 16.sp, textAlign = TextAlign.Center) }
            }
        }

        item {
            Card(Modifier.clickable { vm.screen = Screen.Live }) {
                Text("🎵  Tuner & live chords", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Label("Tune your instrument, or see chords and piano keys as you play. Works without the PC.")
            }
        }

        val t = vm.task
        if (t != null) {
            item {
                Card {
                    if (t.error != null) {
                        Text("Couldn't finish", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ErrorRed)
                        Spacer(Modifier.height(6.dp))
                        Text(t.error, fontSize = 16.sp)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.dismissTask() }) { Text("OK", fontSize = 17.sp) }
                    } else {
                        Text(t.step, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(12.dp))
                        val p = t.progress
                        if (p == null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(8.dp))
                        } else {
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(8.dp))
                            Spacer(Modifier.height(4.dp))
                            Label("${(p * 100).toInt()}%")
                        }
                        Spacer(Modifier.height(8.dp))
                        Label("A song usually takes 1–4 minutes. You can keep the app open.")
                        TextButton(onClick = { vm.cancel() }) { Text("Cancel", fontSize = 16.sp) }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text("My songs", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        if (vm.songs.isEmpty()) {
            item { Label("Songs you read will be saved here.") }
        }
        items(vm.songs, key = { it.id }) { song ->
            val unread = !vm.store.hasAnalysis(song.id)
            SongRow(song, vm.store.dir(song.id), unread = unread, canRead = !vm.working && vm.hasServer,
                onRead = { vm.reanalyse(song.id, vm.mode) },
                onOpen = { if (unread) vm.reanalyse(song.id, vm.mode) else vm.screen = Screen.Song(song.id) },
                onDelete = { toDelete = song })
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    val d = toDelete
    if (d != null) {
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this song?") },
            text = { Text("\"${d.title}\" and its chords will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteSong(d.id); toDelete = null }) { Text("Delete", color = ErrorRed) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Keep") } }
        )
    }
}

@Composable
private fun SongRow(
    song: SongMeta, dir: File, unread: Boolean, canRead: Boolean,
    onRead: () -> Unit, onOpen: () -> Unit, onDelete: () -> Unit
) {
    val date = remember(song.created) {
        SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(song.created))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(CardWhite, RoundedCornerShape(14.dp))
            .clickable { onOpen() }
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(song, dir)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            if (unread) {
                Text("Chords not read yet · $date", fontSize = 14.sp, color = ErrorRed)
                Spacer(Modifier.height(4.dp))
                Button(onClick = onRead, enabled = canRead, modifier = Modifier.heightIn(min = 40.dp)) {
                    Text("Read chords", fontSize = 15.sp)
                }
            } else {
                val bpm = if (song.bpm > 0) " · ${song.bpm.toInt()} BPM" else ""
                Label("Key ${song.key}$bpm · $date")
            }
        }
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = onDelete) { Text("Delete", color = Muted, fontSize = 14.sp) }
    }
}

/** YouTube picture (16:9), or a music note for phone files / recordings. */
@Composable
private fun Thumb(song: SongMeta, dir: File) {
    val img = remember(song.id, song.thumb) {
        if (song.thumb.isEmpty()) null
        else try { BitmapFactory.decodeFile(File(dir, song.thumb).absolutePath)?.asImageBitmap() } catch (e: Exception) { null }
    }
    val shape = RoundedCornerShape(8.dp)
    if (img != null) {
        Image(img, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.width(96.dp).height(54.dp).clip(shape))
    } else {
        Box(Modifier.width(96.dp).height(54.dp).background(TealSoft, shape), contentAlignment = Alignment.Center) {
            Text(if (song.source == "recording") "🎙" else "♪", fontSize = 24.sp, color = Teal)
        }
    }
}
