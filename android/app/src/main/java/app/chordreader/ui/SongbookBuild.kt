package app.chordreader.ui

import app.chordreader.data.LyricLine
import app.chordreader.data.Lyrics

/**
 * Songbook rows (chords written above the words). Plain Kotlin, no Android classes, so it can be tested on a PC.
 * The screen (SongbookPane) and the exports (PDF / picture / Word) both use these rows.
 */

/** One piece of a songbook line with the chord(s) above it ("" = none). glue = continues the previous word (no space). */
data class BookWord(val chord: String, val word: String, val glue: Boolean = false)

/**
 * One row of the songbook.
 * line >= 0: a lyrics line (index into lyrics.lines); label = section name shown above it ("" = none).
 * line = -1: chords only (Intro / Instrumental / Outro).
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

/** Seconds per bar (4 beats), used to decide when a gap between lines is long enough for its own chord row. */
private fun gapForRow(beats: DoubleArray): Double {
    val barSec = if (beats.size > 8) 4 * (beats[beats.size - 1] - beats[0]) / (beats.size - 1) else 2.0
    return maxOf(4.0, 2 * barSec)
}

/** Thai vowel / tone marks belong to the letter before them: never start a piece with one. */
private fun isMark(c: Char): Boolean {
    val t = Character.getType(c)
    return t == Character.NON_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt() ||
        t == Character.COMBINING_SPACING_MARK.toInt()
}

/**
 * Where (character offset in the line) each sung word starts, from the AI word timings.
 * Returns null when the timings don't fit the text (e.g. the owner edited the line).
 */
private fun wordOffsets(l: LyricLine): List<Pair<Double, Int>>? {
    if (l.words.isEmpty()) return null
    val out = ArrayList<Pair<Double, Int>>()
    var cur = 0
    for (w in l.words) {
        val at = l.text.indexOf(w.text, cur)
        if (at < 0) continue
        var off = at
        while (off > 0 && isMark(l.text[off])) off--
        out.add(w.start to off)
        cur = at + w.text.length
    }
    return if (out.size >= (l.words.size * 0.6)) out else null
}

/**
 * Build songbook rows: chords placed over the lyric words.
 *
 * With AI word timings (Groq / Whisper): each chord goes over the word sung when it changes (exact).
 * Without them (lyrics database gives only when a LINE starts): the line's time is spread over its
 * letters (long words take longer to sing) -> a good guess, snapped to whole words.
 * Chords in long gaps between lines (> ~2 bars) get their own row (Intro / Instrumental / Outro).
 */
fun buildSongbook(lyrics: Lyrics, beats: DoubleArray, labels: List<String>, duration: Double): List<BookRow> {
    val ch = chordChanges(beats, labels)
    val lines = lyrics.lines
    val rows = ArrayList<BookRow>()
    val gap = gapForRow(beats)
    val sections = sectionLabels(lyrics, beats)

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
        val until = if (next - lineEnd > gap) lineEnd + 0.5 else next - 0.3
        val from = l.start - 0.3      // a chord just before the singing starts belongs to this line
        rows.add(BookRow(i, sections[i] ?: "", placeChords(l, ch, from, until, lineEnd), l.start, until))
        if (next - lineEnd > gap) {
            chordRow(if (i + 1 < lines.size) "Instrumental" else "Outro", lineEnd + 0.5, next - 0.3)
        }
    }
    return rows
}

private fun placeChords(l: LyricLine, ch: List<Change>, from: Double, until: Double, lineEnd: Double): List<BookWord> {
    val text = l.text
    // space-separated words with their start offsets
    val spaceWords = ArrayList<Int>()
    for (k in text.indices) if (text[k] != ' ' && (k == 0 || text[k - 1] == ' ')) spaceWords.add(k)
    if (spaceWords.isEmpty()) return emptyList()

    val exact = wordOffsets(l)
    val offsetAt: (Double) -> Int = if (exact != null) { t ->
        exact.lastOrNull { it.first <= t + 0.1 }?.second ?: spaceWords[0]
    } else {
        val totalChars = text.length.coerceAtLeast(1)
        val singDur = (lineEnd - l.start).coerceAtLeast(0.5)
        val estimate: (Double) -> Int = { t ->
            val pos = ((t - l.start) / singDur * totalChars).toInt().coerceIn(0, totalChars - 1)
            spaceWords.lastOrNull { it <= pos + 1 } ?: spaceWords[0]
        }
        estimate
    }

    // chords per offset
    val over = LinkedHashMap<Int, ArrayList<String>>()
    fun add(off: Int, c: String) {
        val list = over.getOrPut(off) { ArrayList() }
        if (list.lastOrNull() != c) list.add(c)
    }
    val first = chordAt(ch, l.start)
    val inside = ch.filter { it.t > from && it.t < until }
    // chord already playing when the line starts goes over the first word
    if (first.isNotEmpty() && first != "N.C." && (inside.isEmpty() || inside[0].t > l.start + 0.15)) add(spaceWords[0], first)
    for (c in inside) if (c.chord != "N.C.") add(offsetAt(maxOf(c.t, l.start)), c.chord)

    // pieces: split at every space-word start and at every chord offset (exact timings can be inside a word)
    val cuts = (spaceWords + over.keys).toSortedSet().toList()
    val spaceSet = spaceWords.toHashSet()
    return cuts.mapIndexedNotNull { n, a ->
        val b = if (n + 1 < cuts.size) cuts[n + 1] else text.length
        val piece = text.substring(a, b).trimEnd()
        if (piece.isEmpty()) null
        else BookWord(over[a]?.joinToString("  ") ?: "", piece, glue = a !in spaceSet)
    }
}

// ---------------------------------------------------------------- sections ([Verse] / [Chorus] / [Bridge])

private fun normLine(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

/** 0..1 similarity (1 - edit distance / longer length). */
private fun similar(a: String, b: String): Boolean {
    if (a == b) return a.isNotEmpty()
    if (a.isEmpty() || b.isEmpty()) return false
    val n = a.length
    val m = b.length
    if (minOf(n, m) < 0.7 * maxOf(n, m)) return false
    var prev = IntArray(m + 1) { it }
    var cur = IntArray(m + 1)
    for (i in 1..n) {
        cur[0] = i
        for (j in 1..m) {
            cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        val t = prev; prev = cur; cur = t
    }
    return 1.0 - prev[m].toDouble() / maxOf(n, m) >= 0.8
}

/**
 * Section names by the first line of each section: auto-detected, then the owner's own names on top.
 *
 * How: lines that read (almost) the same get the same group number. The run of 2+ lines that repeats
 * most (times x length) is the Chorus. The other lines form blocks (split by choruses and long
 * instrumental gaps): Verse 1, Verse 2 ...; a block that appears only once, after the 2nd chorus, is the Bridge.
 */
fun sectionLabels(lyrics: Lyrics, beats: DoubleArray): Map<Int, String> {
    val auto = autoSections(lyrics, beats)
    val out = HashMap(auto)
    lyrics.sections.forEach { (k, v) -> if (v.isBlank()) out.remove(k) else out[k] = v.trim() }
    return out
}

fun autoSections(lyrics: Lyrics, beats: DoubleArray): Map<Int, String> {
    val lines = lyrics.lines
    val n = lines.size
    if (n < 4) return emptyMap()
    val gap = gapForRow(beats)

    val norm = lines.map { normLine(it.text) }
    val cls = IntArray(n)
    for (i in 0 until n) {
        cls[i] = i
        for (j in 0 until i) if (similar(norm[i], norm[j])) { cls[i] = cls[j]; break }
    }

    fun occurrences(seq: List<Int>): List<Int> {
        val at = ArrayList<Int>()
        var i = 0
        while (i + seq.size <= n) {
            if ((seq.indices).all { cls[i + it] == seq[it] }) { at.add(i); i += seq.size } else i++
        }
        return at
    }

    // best repeated run of lines = chorus
    var best: List<Int>? = null
    var bestAt: List<Int> = emptyList()
    var bestScore = 0
    val tried = HashSet<List<Int>>()
    for (i in 0 until n) for (j in i + 1 until n) {
        if (cls[i] != cls[j]) continue
        var len = 0
        while (j + len < n && i + len < j && len < 10 && cls[i + len] == cls[j + len]) len++
        if (len < 2) continue
        val seq = cls.slice(i until i + len)
        if (!tried.add(seq)) continue
        val at = occurrences(seq)
        val score = at.size * len
        if (at.size >= 2 && (score > bestScore || (score == bestScore && len > (best?.size ?: 0)))) {
            best = seq; bestAt = at; bestScore = score
        }
    }

    val isChorus = BooleanArray(n)
    best?.let { s -> bestAt.forEach { a -> for (k in s.indices) isChorus[a + k] = true } }

    // blocks of lines (chorus occurrences are blocks of their own)
    val out = HashMap<Int, String>()
    val blocks = ArrayList<IntRange>()
    var start = 0
    for (i in 1..n) {
        val brk = i == n ||
            isChorus[i] != isChorus[i - 1] ||
            (isChorus[i] && bestAt.contains(i)) ||                       // chorus right after chorus
            lines[i].start - (if (lines[i - 1].end > lines[i - 1].start) lines[i - 1].end else lines[i].start) > gap
        if (brk) { blocks.add(start until i); start = i }
    }
    if (best == null && blocks.size < 2) return emptyMap()

    val chorusStarts = bestAt.toSet()
    var verse = 0
    var choruses = 0
    var bridgeDone = false
    for (b in blocks) {
        val f = b.first
        if (isChorus[f]) {
            if (f in chorusStarts) { out[f] = "Chorus"; choruses++ }
            continue
        }
        // the song often ends with part of the chorus again
        val chorusSet = best?.toSet() ?: emptySet()
        if (best != null && cls[f] == best[0] && b.count { cls[it] in chorusSet } * 2 >= b.count()) {
            out[f] = "Chorus"; choruses++
            continue
        }
        val once = b.all { k -> (0 until n).none { o -> o !in b && cls[o] == cls[k] } }
        val beforeChorus = b.last + 1 < n && isChorus[b.last + 1]
        if (!bridgeDone && choruses >= 2 && once && (beforeChorus || b.last == n - 1) && b.count() <= 8 && verse >= 1) {
            out[f] = "Bridge"; bridgeDone = true
        } else {
            verse++
            out[f] = "Verse $verse"
        }
    }
    if (verse == 1 && best == null) out.remove(0)
    return out
}
