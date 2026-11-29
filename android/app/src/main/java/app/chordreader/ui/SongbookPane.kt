package app.chordreader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chordreader.data.Lyrics

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SongbookPane(
    lyrics: Lyrics, beats: DoubleArray, labels: List<String>, duration: Double,
    tSong: Double, follow: Boolean, onTapLine: (Int) -> Unit, modifier: Modifier
) {
    val rows = remember(lyrics, beats, labels) { buildSongbook(lyrics, beats, labels, duration) }
    val cur = rows.indexOfLast { it.start <= tSong }
    val state = rememberLazyListState()
    LaunchedEffect(cur, follow) {
        if (follow && cur >= 0) state.animateScrollToItem((cur - 1).coerceAtLeast(0))
    }
    Column(modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(rows) { r, row ->
                val isCur = r == cur && tSong < row.end + 1.0
                val bg = if (isCur) TealSoft else Color.Transparent
                val base = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .background(bg, RoundedCornerShape(10.dp))
                Column((if (row.line >= 0) base.clickable { onTapLine(row.line) } else base)
                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                    if (row.line < 0) {
                        Text("[${row.label}]", fontSize = 14.sp, color = Muted, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.words.forEach {
                                Text(it.chord, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Teal)
                            }
                        }
                    } else {
                        if (row.label.isNotEmpty()) {
                            Text("[${row.label}]", fontSize = 14.sp, color = Muted, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 2.dp))
                        }
                        FlowRow {
                            row.words.forEachIndexed { k, w ->
                                // a space between words; none inside a word split by a chord
                                Column(Modifier.padding(start = if (k == 0 || w.glue) 0.dp else 6.dp)) {
                                    // chord line above the word (a space keeps all words on the same baseline)
                                    Text(if (w.chord.isEmpty()) " " else w.chord, fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold, color = Teal, maxLines = 1, softWrap = false)
                                    Text(w.word, fontSize = 19.sp,
                                        fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Normal, color = Ink)
                                }
                            }
                        }
                    }
                }
            }
        }
        val exact = remember(lyrics) { lyrics.lines.any { it.words.isNotEmpty() } }
        Label(if (exact) "Chords placed by the AI's word timings · tap a line to fix words, rename its section or play from there"
              else "Chords placed by timing (good guess) · tap a line to fix words, rename its section or play from there")
    }
}
