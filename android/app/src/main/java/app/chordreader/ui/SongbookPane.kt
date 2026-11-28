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

/** One word of a songbook line, with the chord(s) written above it ("" = none). */
data class BookWord(val chord: String, val word: String)

/**
 * One row of the songbook.
 * line >= 0: a lyrics line (index into lyrics.lines). line = -1: chords only (intro / instrumental / outro).
 */
data class BookRow(val line: Int, val label: String, val words: List<BookWord>, val start: Double, val end: Double)

/** A chord change: time (s) + chord name (already transposed). */
private data class Change(val t: Double, val chord: String)

private fun chordChanges(beats: DoubleArray, labels: List<String>): List<Change> {
    val out = ArrayList<Change>()
    for (i in beats.indices) {
        if (i >= labels.size) break
        if (i == 0 || labels[i] != labels[i - 1]) out.add(Change(beats[i], labels[i]))
    }
    return out
}

/** Chord playing at time t ("" before the first beat). */
private fun chordAt(ch: List<Change>, t: Double): String = ch.lastOrNull { it.t <= t }?.chord ?: ""

/**
 * Build songbook rows: chords placed over the lyric words.
 *
 * Why it's an estimate: the lyrics database only gives the time a LINE starts, not each word.
 * So inside a line we spread the time over the letters (long words take longer to sing)
 * and put each chord change over the word being sung at that moment.
 * Chords in long gaps between lines (> ~2 bars) get their own row (Intro / Instrumental / Outro).
 */
fun buildSongbook(lyrics: Lyrics, beats: DoubleArray, labels: List<String>, duration: Double): List<BookRow> {
    val ch = chordChanges(beats, labels)
    val lines = lyrics.lines
    val rows = ArrayList<BookRow>()
    val barSec = if (beats.size > 8) 4 * (beats[beats.size - 1] - beats[0]) / (beats.size - 1) else 2.0
    val gapForRow = maxOf(4.0, 2 * barSec)

    fun chordRow(label: String, a: Double, b: Double) {
        val names = ch.filter { it.t >= a && it.t < b && it.chord != "N.C." }.map { it.chord }
        if (names.isNotEmpty()) rows.add(BookRow(-1, label, names.map { BookWord(it, "") }, a, b))
    }

    if (lines.isEmpty()) return rows
    chordRow("Intro", 0.0, lines[0].start - 0.3)
    for (i in lines.indices) {
        val l = lines[i]
        val next = if (i + 1 < lines.size) lines[i + 1].start else duration
        val lineEnd = if (l.end > l.start) l.end else next
        // short gap -> those chords belong at the end of this line; long gap -> own row
        val until = if (next - lineEnd > gapForRow) lineEnd + 0.5 else next - 0.3
        val from = l.start - 0.3      // a chord just before the singing starts belongs to this line

        // words and their estimated start times
        val words = l.text.split(" ").filter { it.isNotEmpty() }
        val totalChars = words.sumOf { it.length + 1 }.coerceAtLeast(1)
        val singDur = (lineEnd - l.start).coerceAtLeast(0.5)
        var acc = 0
        val wordT = words.map { w -> (l.start + singDur * acc / totalChars).also { acc += w.length + 1 } }

        val over = Array(words.size) { ArrayList<String>() }
        if (words.isNotEmpty()) {
            val first = chordAt(ch, l.start)
            val inside = ch.filter { it.t > from && it.t < until }
            // chord already playing when the line starts goes over the first word
            if (first.isNotEmpty() && first != "N.C." && (inside.isEmpty() || inside[0].t > l.start + 0.15)) over[0].add(first)
            for (c in inside) {
                if (c.chord == "N.C.") continue
                var k = 0
                while (k + 1 < words.size && wordT[k + 1] <= c.t + 0.1) k++
                if (over[k].lastOrNull() != c.chord) over[k].add(c.chord)
            }
        }
        rows.add(BookRow(i, "", words.mapIndexed { k, w -> BookWord(over[k].joinToString("  "), w) }, l.start, until))
        if (next - lineEnd > gapForRow) {
            chordRow(if (i + 1 < lines.size) "Instrumental" else "Outro", lineEnd + 0.5, next - 0.3)
        }
    }
    return rows
}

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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.words.forEach { w ->
                                Column {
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
        Label("Chords are placed by timing (good guess) · tap a line to fix words or play from there")
    }
}
