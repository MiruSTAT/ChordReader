package app.chordreader.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.chordreader.MainViewModel
import app.chordreader.Screen
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records the microphone to an .m4a file (AAC). Why AAC: small file -> quick upload to the PC. */
class MicRecorder(private val context: Context) {
    private var rec: MediaRecorder? = null
    var file: File? = null
        private set

    fun start(): Boolean = try {
        val f = File(context.cacheDir, "recording_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(44100)
        r.setAudioEncodingBitRate(128_000)
        r.setOutputFile(f.absolutePath)
        r.prepare()
        r.start()
        rec = r
        file = f
        true
    } catch (e: Exception) {
        release()
        false
    }

    /** Returns the finished file, or null if the recording failed (e.g. stopped too soon). */
    fun stop(): File? {
        val r = rec ?: return null
        val ok = try { r.stop(); true } catch (e: Exception) { false }
        release()
        return if (ok) file else { file?.delete(); null }
    }

    fun release() {
        try { rec?.release() } catch (e: Exception) { }
        rec = null
    }
}

@Composable
fun RecordScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val recorder = remember { MicRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var title by remember {
        mutableStateOf("Recording " + SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date()))
    }

    DisposableEffect(Unit) {
        onDispose { if (recording) recorder.stop()?.delete() else recorder.release() }
    }
    LaunchedEffect(recording) {
        while (recording) {
            delay(1000)
            seconds++
            if (seconds >= 15 * 60) {            // server limit: 15 minutes
                done = recorder.stop(); recording = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.Home }) { Text("← Back", fontSize = 17.sp) }
            Title("Record")
        }
        if (!granted) {
            Card {
                Text("Microphone needed", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Label("Chord Reader needs the microphone to record you or the music around you.")
                Spacer(Modifier.height(10.dp))
                Button(onClick = { ask.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Allow microphone", fontSize = 17.sp) }
            }
            return@Column
        }
        Card {
            Label("Play or sing near the phone. Louder and closer = better chords.")
            Spacer(Modifier.height(12.dp))
            Text("%d:%02d".format(seconds / 60, seconds % 60), fontSize = 56.sp, fontWeight = FontWeight.Bold,
                color = if (recording) ErrorRed else Ink, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(12.dp))
            if (done == null) {
                Button(
                    onClick = {
                        error = null
                        if (recording) {
                            done = recorder.stop(); recording = false
                            if (done == null) error = "The recording didn't work. Try recording a little longer."
                        } else {
                            seconds = 0
                            recording = recorder.start()
                            if (!recording) error = "Couldn't start the microphone. Is another app using it?"
                        }
                    },
                    colors = if (recording) ButtonDefaults.buttonColors(containerColor = ErrorRed) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                ) { Text(if (recording) "■  Stop" else "●  Start recording", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            } else {
                OutlinedTextField(value = title, onValueChange = { title = it }, singleLine = true,
                    label = { Text("Name") }, textStyle = TextStyle(fontSize = 17.sp), modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { done?.let { vm.startRecording(it, title.ifBlank { "Recording" }) }; done = null },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                ) { Text("Get chords", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { done?.delete(); done = null; seconds = 0 },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) { Text("Delete and record again", fontSize = 16.sp) }
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = ErrorRed, fontSize = 15.sp)
            }
        }
    }
}
