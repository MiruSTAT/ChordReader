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
}
