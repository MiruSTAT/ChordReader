package app.chordreader.music

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time listening ON THE PHONE (no server):
 *  - Tuner: YIN pitch detection -> note + cents (one note at a time works best)
 *  - Live chords: FFT -> energy per piano key -> chroma (12 note classes) -> best chord template
 *  - Keys: the strongest notes, to light up the on-screen piano
 *
 * Why YIN for the tuner: it finds the real (fundamental) pitch of a string or voice and
 * rarely jumps an octave, unlike just picking the loudest FFT peak.
 * Why chroma templates for chords: fast and simple; works for strummed/held chords.
 * Several notes at once is hard to detect exactly (overtones look like extra notes),
 * so the lit keys are a good guess, not perfect.
 */
class LiveAudio {
    // ---- results (read by the screen)
    var level by mutableFloatStateOf(0f)        // 0..1 loudness
        private set
    var freq by mutableFloatStateOf(0f)         // Hz, 0 = no clear note
        private set
    var noteName by mutableStateOf("—")
        private set
    var cents by mutableFloatStateOf(0f)        // -50..+50
        private set
    var chord by mutableStateOf("—")
        private set
    var keys by mutableStateOf<Set<Int>>(emptySet())   // MIDI note numbers
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var thread: Thread? = null

    private val inRate = 44100
    private val sr = 22050f                     // we halve the rate: plenty for music, half the work
    private val fftN = 8192                     // 0.37 s window -> 2.7 Hz per bin (fine enough for low notes)
    private val yinN = 2048

    @SuppressLint("MissingPermission")          // the screen asks for the permission first
    fun start() {
        if (running) return
        running = true
        thread = Thread {
            val minBuf = AudioRecord.getMinBufferSize(inRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, inRate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 4096 * 4))
            } catch (e: Exception) { null }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                main.post { error = "Couldn't open the microphone." }
                running = false
                rec?.release()
                return@Thread
            }
            rec.startRecording()
            val chunk = ShortArray(4096)
            val ring = FloatArray(fftN)              // last fftN samples at 22 kHz
            val window = FloatArray(fftN) { (0.5 - 0.5 * cos(2 * PI * it / (fftN - 1))).toFloat() }
            val re = FloatArray(fftN)
            val im = FloatArray(fftN)
            val noteE = FloatArray(128)
            val smooth = FloatArray(128)
            val recentF = ArrayDeque<Float>()
            var candidate = ""
            var candidateCount = 0
            var shownChord = "—"
            try {
                while (running) {
                    val n = rec.read(chunk, 0, chunk.size)
                    if (n <= 0) continue
                    val half = n / 2
                    // shift ring left and append new (averaged pairs = simple low-pass + half rate)
                    System.arraycopy(ring, half, ring, 0, fftN - half)
                    var sumSq = 0.0
                    for (i in 0 until half) {
                        val v = (chunk[2 * i] + chunk[2 * i + 1]) / 65536f
                        ring[fftN - half + i] = v
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / half).toFloat()
                    val lvl = (rms * 12f).coerceIn(0f, 1f)
                    val loudEnough = rms > 0.006f

                    // ---------- tuner (YIN on the newest samples)
                    var f = if (loudEnough) yin(ring, fftN - yinN, yinN) else 0f
                    if (f > 0) {
                        recentF.addLast(f); if (recentF.size > 5) recentF.removeFirst()
                        f = recentF.sorted()[recentF.size / 2]          // median: ignores single jumps
                    } else recentF.clear()

                    // ---------- spectrum -> energy per piano key
                    for (i in 0 until fftN) { re[i] = ring[i] * window[i]; im[i] = 0f }
                    fft(re, im)
                    val binHz = sr / fftN
                    java.util.Arrays.fill(noteE, 0f)
                    for (m in 36..95) {                                  // C2 .. B6
                        val fc = 440f * 2f.pow((m - 69) / 12f)
                        val lo = (fc * 0.9715f / binHz).toInt()        // -1/2 semitone
                        val hi = (fc * 1.0293f / binHz).toInt().coerceAtLeast(lo)  // +1/2 semitone
                        var e = 0f
                        for (b in lo..hi) e += re[b] * re[b] + im[b] * im[b]
                        noteE[m] = sqrt(e)
                    }
                    // overtones of a low note look like higher notes: take part of them away
                    val raw = noteE.copyOf()
                    for (m in 36..95) {
                        if (m + 12 < 128) noteE[m + 12] -= 0.5f * raw[m]
                        if (m + 19 < 128) noteE[m + 19] -= 0.35f * raw[m]
                        if (m + 24 < 128) noteE[m + 24] -= 0.25f * raw[m]
                    }
                    for (m in 0 until 128) {
                        val v = if (loudEnough) noteE[m].coerceAtLeast(0f) else 0f
                        smooth[m] = 0.55f * smooth[m] + 0.45f * v
                    }
                    var maxE = 0f
                    for (m in 36..95) if (smooth[m] > maxE) maxE = smooth[m]
                    val lit = HashSet<Int>()
                    if (loudEnough && maxE > 0f) {
                        (36..95).filter { m ->
                            smooth[m] > 0.3f * maxE && smooth[m] >= smooth[m - 1] && smooth[m] >= smooth[m + 1]
                        }.sortedByDescending { smooth[it] }.take(6).forEach { lit.add(it) }
                    }

                    // ---------- chroma -> chord
                    val chroma = FloatArray(12)
                    for (m in 36..95) chroma[m % 12] += smooth[m]
                    val best = if (loudEnough && maxE > 0f) bestChord(chroma) else "—"
                    if (best == candidate) candidateCount++ else { candidate = best; candidateCount = 1 }
                    if (candidateCount >= 2) shownChord = candidate     // must agree twice: less flicker

                    val name: String
                    val c: Float
                    if (f > 0) {
                        val midi = 69 + 12 * ln(f / 440f) / ln(2f)
                        val r = midi.roundToInt()
                        c = (midi - r) * 100f
                        name = Chords.SHARP[Chords.mod12(r)] + (r / 12 - 1)
                    } else { name = "—"; c = 0f }
                    val outChord = shownChord
                    main.post {
                        level = lvl; freq = f; noteName = name; cents = c; chord = outChord; keys = lit
                    }
                }
            } finally {
                try { rec.stop() } catch (e: Exception) { }
                rec.release()
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread = null
    }

    /** YIN pitch detection. Returns Hz or 0 when there's no clear single note. */
    private fun yin(x: FloatArray, start: Int, len: Int): Float {
        val tauMin = (sr / 1500f).toInt()          // up to ~1500 Hz
        val tauMax = (sr / 50f).toInt()            // down to 50 Hz (guitar low E is 82 Hz)
        val w = len - tauMax
        val d = FloatArray(tauMax + 1)
        for (tau in 1..tauMax) {
            var s = 0f
            for (j in 0 until w) {
                val diff = x[start + j] - x[start + j + tau]
                s += diff * diff
            }
            d[tau] = s
        }
        // cumulative mean normalised difference
        var acc = 0f
        val cm = FloatArray(tauMax + 1)
        cm[0] = 1f
        for (tau in 1..tauMax) {
            acc += d[tau]
            cm[tau] = if (acc == 0f) 1f else d[tau] * tau / acc
        }
        var tau = tauMin
        while (tau < tauMax) {
            if (cm[tau] < 0.15f) {
                while (tau + 1 < tauMax && cm[tau + 1] < cm[tau]) tau++
                break
            }
            tau++
        }
        if (tau >= tauMax || cm[tau] >= 0.15f) return 0f
        // parabolic interpolation for sub-sample accuracy (= more exact cents)
        val a = cm[tau - 1]; val b = cm[tau]; val c = cm[tau + 1]
        val den = a - 2 * b + c
        val shift = if (abs(den) > 1e-9f) 0.5f * (a - c) / den else 0f
        return sr / (tau + shift)
    }

    /** Best matching chord for a 12-note chroma (cosine similarity with chord templates). */
    private fun bestChord(chroma: FloatArray): String {
        var norm = 0f
        for (v in chroma) norm += v * v
        norm = sqrt(norm)
        if (norm <= 0f) return "—"
        var best = "—"
        var bestScore = 0.55f                       // below this: not sure, show nothing
        for (root in 0 until 12) {
            for ((suffix, tones) in Chords.LIVE_TYPES) {
                var dot = 0f
                for (t in tones) dot += chroma[(root + t) % 12]
                var score = dot / (norm * sqrt(tones.size.toFloat()))
                if (tones.size > 3) score *= 0.96f   // prefer simple chords when it's close
                if (suffix == "dim" || suffix == "aug") score *= 0.95f
                if (score > bestScore) { bestScore = score; best = Chords.SHARP[root] + suffix }
            }
        }
        return best
    }

    /** In-place radix-2 FFT (n must be a power of two). */
    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
