package app.chordreader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.music.GuitarShapes

/** A small guitar chord box: 6 strings (low E on the left), 4 frets, dots = fingers. */
@Composable
fun ChordDiagram(label: String, highlight: Boolean, modifier: Modifier = Modifier) {
    val shape = remember(label) { GuitarShapes.shapeFor(label) }
    Column(
        modifier
            .background(if (highlight) TealSoft else CardWhite, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
        if (shape == null) {
            Box(Modifier.size(70.dp, 76.dp), contentAlignment = Alignment.Center) {
                Label("no shape")
            }
        } else {
            ShapeBox(shape)
        }
    }
}

@Composable
private fun ShapeBox(shape: IntArray) {
        val played = shape.filter { it > 0 }
        val maxFret = played.maxOrNull() ?: 0
        val minFret = played.minOrNull() ?: 1
        val base = if (maxFret <= 4) 1 else minFret
        Row {
            Text(
                if (base > 1) "${base}fr" else "",
                fontSize = 11.sp, color = Muted,
                modifier = Modifier.width(20.dp).padding(top = 18.dp)
            )
            Canvas(Modifier.size(56.dp, 76.dp)) {
                val top = 14.dp.toPx()
                val left = 4.dp.toPx()
                val w = size.width - 2 * left
                val h = size.height - top - 2.dp.toPx()
                val sGap = w / 5f
                val fGap = h / 4f
                val thin = 1.5.dp.toPx()
                // nut (thick line) when the diagram starts at fret 1
                drawLine(Ink, Offset(left, top), Offset(left + w, top), if (base == 1) 4.dp.toPx() else thin)
                for (f in 1..4) {
                    drawLine(Line, Offset(left, top + f * fGap), Offset(left + w, top + f * fGap), thin)
                }
                for (s in 0..5) {
                    drawLine(Muted, Offset(left + s * sGap, top), Offset(left + s * sGap, top + h), thin)
                }
                val mark = 3.5.dp.toPx()
                val markY = top - 7.dp.toPx()
                shape.forEachIndexed { s, fret ->
                    val x = left + s * sGap
                    when {
                        fret < 0 -> {   // X = don't play
                            drawLine(Muted, Offset(x - mark, markY - mark), Offset(x + mark, markY + mark), thin)
                            drawLine(Muted, Offset(x - mark, markY + mark), Offset(x + mark, markY - mark), thin)
                        }
                        fret == 0 -> drawCircle(Muted, mark, Offset(x, markY), style = Stroke(thin))
                        else -> {
                            val row = (fret - base).coerceIn(0, 3)
                            drawCircle(Teal, minOf(sGap, fGap) * 0.36f, Offset(x, top + (row + 0.5f) * fGap))
}
}
}
}
}
}
