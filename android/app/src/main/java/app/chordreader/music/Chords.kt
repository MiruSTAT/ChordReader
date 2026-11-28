package app.chordreader.music

/** Chord names: read, transpose, simplify and spell them correctly for the key. */
object Chords {
    val SHARP = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val FLAT = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")

    private val PC: Map<String, Int> = HashMap<String, Int>().apply {
        SHARP.forEachIndexed { i, n -> put(n, i) }
        FLAT.forEachIndexed { i, n -> put(n, i) }
        put("Cb", 11); put("Fb", 4); put("E#", 5); put("B#", 0)
    }
    private val CHORD_RX = Regex("^([A-G][#b]?)(.*?)(?:/([A-G][#b]?))?$")
    private val KEY_RX = Regex("^([A-G][#b]?)(m?)$")

    data class Parsed(val root: Int, val suffix: String, val bass: Int?)
    data class Key(val tonic: Int, val minor: Boolean)

    fun mod12(x: Int) = ((x % 12) + 12) % 12

    fun parse(label: String): Parsed? {
        val t = label.trim()
        if (t.isEmpty() || t == "N" || t == "N.C." || t == "X") return null
        val m = CHORD_RX.matchEntire(t) ?: return null
        val root = PC[m.groupValues[1]] ?: return null
        val bassText = m.groupValues[3]
        val bass = if (bassText.isEmpty()) null else PC[bassText]
        return Parsed(root, m.groupValues[2], bass)
    }

    fun isValid(label: String): Boolean {
        val t = label.trim()
        return t == "N" || t == "N.C." || parse(t) != null
    }

    fun noteName(pc: Int, flats: Boolean): String = (if (flats) FLAT else SHARP)[mod12(pc)]

    /** Simple mode: keep only the chord types beginners read easily. */
    fun simplifySuffix(s: String): String = when (s) {
        "", "m", "7", "m7", "maj7", "dim", "aug", "sus4", "sus2" -> s
        "maj9", "maj13" -> "maj7"
        "5", "6", "add9" -> ""
        "m7b5", "dim7" -> "dim"
        "9", "11", "13", "7sus4" -> "7"
        "m6", "madd9", "m(maj7)" -> "m"
        "m9", "m11", "m13" -> "m7"
        else -> if (s.startsWith("m") && !s.startsWith("maj")) "m" else ""
    }

    /** label in the song's original key -> what to show (after transpose/capo). */
    fun render(label: String, shift: Int, flats: Boolean, simple: Boolean): String {
        val p = parse(label) ?: return "N.C."
        val suffix = if (simple) simplifySuffix(p.suffix) else p.suffix
        var s = noteName(p.root + shift, flats) + suffix
        if (!simple && p.bass != null) s += "/" + noteName(p.bass + shift, flats)
        return s
    }

    fun parseKey(k: String): Key? {
        val m = KEY_RX.matchEntire(k.trim()) ?: return null
        val pc = PC[m.groupValues[1]] ?: return null
        return Key(pc, m.groupValues[2] == "m")
    }

    private val FLAT_MAJOR = setOf(5, 10, 3, 8, 1, 6)   // F Bb Eb Ab Db Gb
    private val FLAT_MINOR = setOf(2, 7, 0, 5, 10, 3)   // Dm Gm Cm Fm Bbm Ebm

    fun usesFlats(key: Key): Boolean =
        if (key.minor) mod12(key.tonic) in FLAT_MINOR else mod12(key.tonic) in FLAT_MAJOR

    fun shiftKey(key: Key, shift: Int) = Key(mod12(key.tonic + shift), key.minor)

    fun keyName(key: Key): String = noteName(key.tonic, usesFlats(key)) + if (key.minor) "m" else ""

    /** Notes of each chord type, in semitones above the root (used for the piano). */
    private val INTERVALS: Map<String, IntArray> = mapOf(
        "" to intArrayOf(0, 4, 7), "m" to intArrayOf(0, 3, 7), "5" to intArrayOf(0, 7),
        "7" to intArrayOf(0, 4, 7, 10), "m7" to intArrayOf(0, 3, 7, 10), "maj7" to intArrayOf(0, 4, 7, 11),
        "dim" to intArrayOf(0, 3, 6), "dim7" to intArrayOf(0, 3, 6, 9), "m7b5" to intArrayOf(0, 3, 6, 10),
        "aug" to intArrayOf(0, 4, 8), "sus2" to intArrayOf(0, 2, 7), "sus4" to intArrayOf(0, 5, 7),
        "7sus4" to intArrayOf(0, 5, 7, 10), "6" to intArrayOf(0, 4, 7, 9), "m6" to intArrayOf(0, 3, 7, 9),
        "add9" to intArrayOf(0, 4, 7, 14), "madd9" to intArrayOf(0, 3, 7, 14),
        "9" to intArrayOf(0, 4, 7, 10, 14), "maj9" to intArrayOf(0, 4, 7, 11, 14), "m9" to intArrayOf(0, 3, 7, 10, 14),
        "11" to intArrayOf(0, 7, 10, 14, 17), "m11" to intArrayOf(0, 3, 7, 10, 17),
        "13" to intArrayOf(0, 4, 10, 14, 21), "maj13" to intArrayOf(0, 4, 11, 14, 21), "m13" to intArrayOf(0, 3, 10, 14, 21),
        "m(maj7)" to intArrayOf(0, 3, 7, 11)
    )

    /**
     * Piano keys for a chord, as semitones from the C at the left of the keyboard (0..23).
     * Root position, starting in the first octave; a slash bass is added below.
     */
    fun pianoKeys(label: String): List<Int>? {
        val p = parse(label) ?: return null
        val iv = INTERVALS[p.suffix] ?: INTERVALS[simplifySuffix(p.suffix)] ?: return null
        val root = mod12(p.root)
        val bass = p.bass?.let { mod12(it) }
        // a bass note that is higher than the root: move the chord up one octave so the bass sits below it
        val lift = if (bass != null && bass != root && bass > root) 12 else 0
        val keys = iv.map { root + lift + it }.filter { it < 24 }.toMutableList()
        if (bass != null && bass != root) keys.add(0, bass)
        return keys.distinct()
    }

    /** Chord templates for live detection: name suffix -> pitch classes. */
    val LIVE_TYPES: List<Pair<String, IntArray>> = listOf(
        "" to intArrayOf(0, 4, 7), "m" to intArrayOf(0, 3, 7), "7" to intArrayOf(0, 4, 7, 10),
        "m7" to intArrayOf(0, 3, 7, 10), "maj7" to intArrayOf(0, 4, 7, 11), "sus4" to intArrayOf(0, 5, 7),
        "sus2" to intArrayOf(0, 2, 7), "dim" to intArrayOf(0, 3, 6), "aug" to intArrayOf(0, 4, 8)
    )
}
