package app.chordreader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.music.Chords

private val WHITE_PC = intArrayOf(0, 2, 4, 5, 7, 9, 11)          // C D E F G A B
private val BLACK_AFTER_WHITE = mapOf(0 to 1, 1 to 3, 3 to 6, 4 to 8, 5 to 10) // white index -> black pc

/**
 * Draws a piano keyboard. [lit] = keys to colour, counted in semitones from the first C (0 = C).
 * Why a Canvas: one drawing is lighter than dozens of little views and easy to scale.
 */
@Composable
fun PianoKeyboard(octaves: Int, lit: Set<Int>, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, height)) {
        val whites = octaves * 7
        val ww = size.width / whites
        val bw = ww * 0.62f
        val bh = size.height * 0.62f
        val thin = 1.dp.toPx()
        for (i in 0 until whites) {
            val key = (i / 7) * 12 + WHITE_PC[i % 7]
            val x = i * ww
            drawRect(if (key in lit) Teal else Color.White, Offset(x, 0f), Size(ww, size.height))
            drawRect(Muted, Offset(x, 0f), Size(ww, size.height), style = Stroke(thin))
        }
        for (i in 0 until whites) {
            val bpc = BLACK_AFTER_WHITE[i % 7] ?: continue
            if (i == whites - 1) continue
            val key = (i / 7) * 12 + bpc
            val x = (i + 1) * ww - bw / 2
            drawRoundRect(if (key in lit) Teal else Ink, Offset(x, 0f), Size(bw, bh), CornerRadius(2.dp.toPx()))
            if (key in lit) drawRoundRect(Ink, Offset(x, 0f), Size(bw, bh), CornerRadius(2.dp.toPx()), style = Stroke(thin))
        }
    }
}

/** Piano chord card: name + 2-octave keyboard with the chord's notes lit. */
@Composable
fun PianoDiagram(label: String, highlight: Boolean, modifier: Modifier = Modifier) {
    val keys = remember(label) { Chords.pianoKeys(label) }
    Column(
        modifier
            .background(if (highlight) TealSoft else CardWhite, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
        if (keys == null) {
            Box(Modifier.size(130.dp, 60.dp), contentAlignment = Alignment.Center) { Label("no notes") }
        } else {
            PianoKeyboard(2, keys.toSet(), 130.dp, 60.dp, Modifier.padding(top = 4.dp))
        }
    }
}
