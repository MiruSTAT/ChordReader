package app.chordreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Calm palette: off-white page, white cards, dark text, ONE accent colour.
val Teal = Color(0xFF0F7F81)
val TealSoft = Color(0xFFDDF2F1)
val Ink = Color(0xFF1B1F23)
val Muted = Color(0xFF5F6670)
val Page = Color(0xFFF7F7F4)
val CardWhite = Color(0xFFFFFFFF)
val Line = Color(0xFFE3E4E0)
val ErrorRed = Color(0xFFB42318)

@Composable
fun ChordTheme(scale: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    // Text size setting: scales every text in the app
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * scale)) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = Teal, onPrimary = Color.White,
                secondary = Teal, onSecondary = Color.White,
                background = Page, onBackground = Ink,
                surface = CardWhite, onSurface = Ink,
                error = ErrorRed
            )
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Page)
                    .systemBarsPadding()
                    .imePadding()
            ) { content() }
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CardWhite, RoundedCornerShape(16.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Muted) {
    Text(text, modifier = modifier, fontSize = 14.sp, color = color)
}
