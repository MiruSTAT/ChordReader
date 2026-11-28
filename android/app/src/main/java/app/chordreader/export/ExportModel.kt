package app.chordreader.export

/**
 * What gets exported: plain data, no Android classes (so the Word writer can be tested on a PC).
 * The song screen builds this from what it shows (after transpose / capo / simple chords).
 */
sealed class Part {
    /** "[Intro]", "[Instrumental]" ... */
    data class Label(val text: String) : Part()
    /** A lyrics line: (chord above the word, word). chord = "" when none. */
    data class Words(val words: List<Pair<String, String>>) : Part()
    /** Chords with no words (intro / solo). */
    data class Chords(val chords: List<String>) : Part()
    /** Chord chart: one entry per bar, one cell per beat ("" = same chord, null = no beat). */
    data class Bars(val bars: List<List<String?>>) : Part()
}

data class ExportSong(
    val title: String,
    val info: String,
    val parts: List<Part>,
    val guitar: List<String>,     // chord pictures to draw (guitar names, capo applied)
    val piano: List<String>,      // piano chord names (as they sound)
)

/** Text helpers shared by Word (fixed-width font) export. */
object PlainLayout {
    /** Width in columns: Thai vowel/tone marks sit on the letter before, so they take no column. */
    fun cols(s: String): Int {
        var n = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val t = Character.getType(cp)
            if (t != Character.NON_SPACING_MARK.toInt() && t != Character.ENCLOSING_MARK.toInt() &&
                t != Character.FORMAT.toInt()) n++
            i += Character.charCount(cp)
        }
        return n
    }

    private fun pad(s: String, to: Int) = s + " ".repeat((to - cols(s)).coerceAtLeast(0))

    /**
     * A lyrics line as (chord line, word line) pairs, each at most maxCols wide.
     * Why: in a fixed-width font a chord written at the same column as its word sits right above it.
     */
    fun pairLines(words: List<Pair<String, String>>, maxCols: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val top = StringBuilder()
        val bottom = StringBuilder()
        var used = 0
        for ((chord, word) in words) {
            val w = maxOf(cols(word) + 1, if (chord.isNotEmpty()) cols(chord) + 1 else 0)
            if (used > 0 && used + w > maxCols) {
                out.add(top.toString().trimEnd() to bottom.toString().trimEnd())
                top.clear(); bottom.clear(); used = 0
            }
            top.append(pad(chord, w))
            bottom.append(pad(word, w))
            used += w
        }
        if (used > 0) out.add(top.toString().trimEnd() to bottom.toString().trimEnd())
        return out
    }

    /** Split a lyrics line into printed lines of at most ~maxCols columns (word + chord widths). */
    fun wrapGroups(words: List<Pair<String, String>>, maxCols: Int): List<List<Pair<String, String>>> {
        val out = ArrayList<List<Pair<String, String>>>()
        var cur = ArrayList<Pair<String, String>>()
        var used = 0
        for (wc in words) {
            val w = maxOf(cols(wc.second), cols(wc.first)) + 1
            if (cur.isNotEmpty() && used + w > maxCols) { out.add(cur); cur = ArrayList(); used = 0 }
            cur.add(wc); used += w
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    /** Chord chart as text lines: "| G   .   C   .   | D   ...". */
    fun barLines(bars: List<List<String?>>, perLine: Int = 4): List<String> {
        val out = ArrayList<String>()
        bars.chunked(perLine).forEach { group ->
            val sb = StringBuilder()
            group.forEach { cells ->
                sb.append("| ")
                cells.forEach { c ->
                    val t = when { c == null -> ""; c.isEmpty() -> "."; else -> c }
                    sb.append(pad(t, maxOf(4, cols(t) + 1)))
                }
            }
            out.add(sb.append("|").toString())
        }
        return out
    }
}
