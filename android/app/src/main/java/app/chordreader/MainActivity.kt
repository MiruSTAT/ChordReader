package app.chordreader

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import app.chordreader.ui.ChordTheme
import app.chordreader.ui.HomeScreen
import app.chordreader.ui.LiveScreen
import app.chordreader.ui.RecordScreen
import app.chordreader.ui.SettingsScreen
import app.chordreader.ui.SongScreen
import app.chordreader.yt.OkDownloader
import org.schabi.newpipe.extractor.NewPipe

class ChordApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(OkDownloader.instance)   // start our YouTube reader once
    }
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShare(intent)
        setContent {
            ChordTheme(scale = vm.textScale) {
                BackHandler(enabled = vm.screen != Screen.Home) { vm.screen = Screen.Home }
                when (val s = vm.screen) {
                    is Screen.Home -> HomeScreen(vm)
                    is Screen.Settings -> SettingsScreen(vm)
                    is Screen.Song -> SongScreen(vm, s.id)
                    is Screen.Record -> RecordScreen(vm)
                    is Screen.Live -> LiveScreen(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** "Share" from the YouTube app gives us text with the link inside. */
    private fun handleShare(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val link = Regex("https?://\\S+").find(text)?.value ?: return
        vm.sharedLink = link
        vm.screen = Screen.Home
    }
}
