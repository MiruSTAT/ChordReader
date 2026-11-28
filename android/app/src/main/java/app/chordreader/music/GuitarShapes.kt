package app.chordreader.music

/**
 * Guitar chord shapes. Frets are listed from the low E string (6th) to high e (1st).
 * -1 = don't play the string, 0 = open string.
 * Open chords come from the list; everything else uses the two standard barre shapes:
 *   E-shape (root on 6th string) and A-shape (root on 5th string).
 */
object GuitarShapes {

    private val OPEN: Map<String, IntArray> = mapOf(
        "0:" to intArrayOf(-1, 3, 2, 0, 1, 0),        // C
        "0:7" to intArrayOf(-1, 3, 2, 3, 1, 0),
        "0:maj7" to intArrayOf(-1, 3, 2, 0, 0, 0),
        "2:" to intArrayOf(-1, -1, 0, 2, 3, 2),       // D
        "2:m" to intArrayOf(-1, -1, 0, 2, 3, 1),
        "2:7" to intArrayOf(-1, -1, 0, 2, 1, 2),
        "2:m7" to intArrayOf(-1, -1, 0, 2, 1, 1),
        "2:maj7" to intArrayOf(-1, -1, 0, 2, 2, 2),
        "2:sus4" to intArrayOf(-1, -1, 0, 2, 3, 3),
        "2:sus2" to intArrayOf(-1, -1, 0, 2, 3, 0),
        "4:" to intArrayOf(0, 2, 2, 1, 0, 0),         // E
        "4:m" to intArrayOf(0, 2, 2, 0, 0, 0),
        "4:7" to intArrayOf(0, 2, 0, 1, 0, 0),
        "4:m7" to intArrayOf(0, 2, 0, 0, 0, 0),
        "4:sus4" to intArrayOf(0, 2, 2, 2, 0, 0),
        "5:maj7" to intArrayOf(-1, -1, 3, 2, 1, 0),   // Fmaj7
        "7:" to intArrayOf(3, 2, 0, 0, 0, 3),         // G
        "7:7" to intArrayOf(3, 2, 0, 0, 0, 1),
        "7:maj7" to intArrayOf(3, 2, 0, 0, 0, 2),
        "9:" to intArrayOf(-1, 0, 2, 2, 2, 0),        // A
        "9:m" to intArrayOf(-1, 0, 2, 2, 1, 0),
        "9:7" to intArrayOf(-1, 0, 2, 0, 2, 0),
        "9:m7" to intArrayOf(-1, 0, 2, 0, 1, 0),
        "9:maj7" to intArrayOf(-1, 0, 2, 1, 2, 0),
        "9:sus4" to intArrayOf(-1, 0, 2, 2, 3, 0),
        "9:sus2" to intArrayOf(-1, 0, 2, 2, 0, 0),
        "11:7" to intArrayOf(-1, 2, 1, 2, 0, 2)       // B7
    )

    private fun eShape(suffix: String, f: Int): IntArray? = when (suffix) {
        "" -> intArrayOf(f, f + 2, f + 2, f + 1, f, f)
        "m" -> intArrayOf(f, f + 2, f + 2, f, f, f)
        "7" -> intArrayOf(f, f + 2, f, f + 1, f, f)
        "m7" -> intArrayOf(f, f + 2, f, f, f, f)
        "maj7" -> intArrayOf(f, -1, f + 1, f + 1, f, -1)
        "sus4" -> intArrayOf(f, f + 2, f + 2, f + 2, f, f)
        else -> null
    }

    private fun aShape(suffix: String, a: Int): IntArray? = when (suffix) {
        "" -> intArrayOf(-1, a, a + 2, a + 2, a + 2, a)
        "m" -> intArrayOf(-1, a, a + 2, a + 2, a + 1, a)
        "7" -> intArrayOf(-1, a, a + 2, a, a + 2, a)
        "m7" -> intArrayOf(-1, a, a + 2, a, a + 1, a)
        "maj7" -> intArrayOf(-1, a, a + 2, a + 1, a + 2, a)
        "sus4" -> intArrayOf(-1, a, a + 2, a + 2, a + 3, a)
        "sus2" -> intArrayOf(-1, a, a + 2, a + 2, a, a)
        "dim" -> intArrayOf(-1, a, a + 1, a + 2, a + 1, -1)
        "aug" -> intArrayOf(-1, a, a + 3, a + 2, a + 2, -1)
        else -> null
    }

    /** Returns frets for the chord label, or null if we don't know a shape. */
    fun shapeFor(label: String): IntArray? {
        val p = Chords.parse(label) ?: return null
        val suffix = Chords.simplifySuffix(p.suffix)
        OPEN["${p.root}:$suffix"]?.let { return it }
        var f = Chords.mod12(p.root - 4)    // E string fret of the root
        var a = Chords.mod12(p.root - 9)    // A string fret of the root
        if (f == 0) f = 12
        if (a == 0) a = 12
        val e = eShape(suffix, f)
        val s = aShape(suffix, a)
        return when {
            e != null && s != null -> if (f <= a) e else s
            e != null -> e
            else -> s
        }
    }
}
