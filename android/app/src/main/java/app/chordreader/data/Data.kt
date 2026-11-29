package app.chordreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Info about a saved song (meta.json). Edits are stored per beat, in the ORIGINAL key. */
data class SongMeta(
    val id: String,
    val title: String,
    val source: String,
    val audio: String,
    val created: Long,
    val key: String,
    val bpm: Double,
    val transpose: Int = 0,
    val capo: Int = 0,
    val edits: Map<Int, String> = emptyMap(),
    /** file name of the YouTube thumbnail in the song folder ("" = none) */
    val thumb: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("source", source); put("audio", audio)
        put("created", created); put("key", key); put("bpm", bpm)
        put("transpose", transpose); put("capo", capo); put("thumb", thumb)
        val e = JSONObject()
        for ((k, v) in edits) e.put(k.toString(), v)
        put("edits", e)
    }

    companion object {
        fun fromJson(o: JSONObject): SongMeta {
            val edits = HashMap<Int, String>()
            val e = o.optJSONObject("edits")
            if (e != null) {
                val it = e.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    k.toIntOrNull()?.let { idx -> edits[idx] = e.getString(k) }
                }
            }
            return SongMeta(
                id = o.getString("id"),
                title = o.optString("title", "Song"),
                source = o.optString("source", ""),
                audio = o.getString("audio"),
                created = o.optLong("created", 0L),
                key = o.optString("key", ""),
                bpm = o.optDouble("bpm", 0.0),
                transpose = o.optInt("transpose", 0),
                capo = o.optInt("capo", 0),
                edits = edits,
                thumb = o.optString("thumb", "")
            )
        }
    }
}

/** The server's result (analysis.json). */
class Analysis(
    val duration: Double,
    val key: String,
    val bpm: Double,
    val beatsPerBar: Int,
    val beats: DoubleArray,
    val barStarts: IntArray,
    val beatChords: Array<String>,
    val mode: String
) {
    companion object {
        fun fromJson(o: JSONObject): Analysis {
            val b = o.getJSONArray("beats")
            val bs = o.optJSONArray("bar_starts") ?: JSONArray()
            val bc = o.getJSONArray("beat_chords")
            return Analysis(
                duration = o.optDouble("duration", 0.0),
                key = o.optString("key", ""),
                bpm = o.optDouble("bpm", 0.0),
                beatsPerBar = o.optInt("beats_per_bar", 4),
                beats = DoubleArray(b.length()) { b.getDouble(it) },
                barStarts = IntArray(bs.length()) { bs.getInt(it) },
                beatChords = Array(bc.length()) { bc.getString(it) },
                mode = o.optString("mode", "standard")
            )
        }
    }
}

/** One sung word (from the AI): start/end in seconds (song time). */
data class LyricWord(val start: Double, val end: Double, val text: String)

/** One lyrics line. start/end in seconds (song time). words = exact word timings (AI only, else empty). */
data class LyricLine(val start: Double, val end: Double, val text: String, val words: List<LyricWord> = emptyList()) {
    fun toJson(): JSONObject = JSONObject().put("start", start).put("end", end).put("text", text).apply {
        if (words.isNotEmpty()) put("words", JSONArray().apply {
            words.forEach { put(JSONObject().put("start", it.start).put("end", it.end).put("text", it.text)) }
        })
    }

    companion object {
        fun fromJson(l: JSONObject): LyricLine {
            val w = l.optJSONArray("words")
            val words = if (w == null) emptyList() else List(w.length()) { k ->
                val o = w.getJSONObject(k)
                LyricWord(o.optDouble("start", 0.0), o.optDouble("end", 0.0), o.optString("text", "").trim())
            }.filter { it.text.isNotEmpty() }
            return LyricLine(l.optDouble("start", 0.0), l.optDouble("end", 0.0), l.optString("text", ""), words)
        }
    }
}

/**
 * lyrics.json: where the lyrics came from + the lines. match = "Artist - Track" found in the database.
 * sections = names the owner gave a section (key = first line index of that section, e.g. 4 -> "Pre-chorus").
 */
data class Lyrics(
    val source: String, val language: String, val lines: List<LyricLine>, val match: String = "",
    val sections: Map<Int, String> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("source", source); put("language", language); put("match", match)
        put("lines", JSONArray().apply { lines.forEach { put(it.toJson()) } })
        if (sections.isNotEmpty()) put("sections", JSONObject().apply {
            sections.forEach { (k, v) -> put(k.toString(), v) }
        })
    }

    companion object {
        fun fromJson(o: JSONObject): Lyrics {
            val a = o.optJSONArray("lines") ?: JSONArray()
            val sec = HashMap<Int, String>()
            o.optJSONObject("sections")?.let { so ->
                so.keys().forEach { k -> k.toIntOrNull()?.let { sec[it] = so.optString(k) } }
            }
            return Lyrics(
                source = o.optString("source", ""),
                language = o.optString("language", ""),
                match = o.optString("match", ""),
                lines = List(a.length()) { i -> LyricLine.fromJson(a.getJSONObject(i)) },
                sections = sec,
            )
        }
    }
}

/** Songs live in the app's private storage: songs/<id>/{audio, analysis.json, meta.json} */
class SongStore(context: Context) {
    private val root = File(context.filesDir, "songs").apply { mkdirs() }

    fun dir(id: String) = File(root, id)
    fun newDir(id: String): File = dir(id).apply { mkdirs() }

    fun list(): List<SongMeta> =
        (root.listFiles() ?: emptyArray()).mapNotNull { readMeta(it.name) }.sortedByDescending { it.created }

    fun readMeta(id: String): SongMeta? = try {
        SongMeta.fromJson(JSONObject(File(dir(id), "meta.json").readText()))
    } catch (e: Exception) {
        null
    }

    fun writeMeta(m: SongMeta) {
        File(dir(m.id), "meta.json").writeText(m.toJson().toString())
    }

    /** False = audio saved but chords not read yet (e.g. the PC couldn't be reached). */
    fun hasAnalysis(id: String): Boolean = File(dir(id), "analysis.json").exists()

    fun readAnalysis(id: String): Analysis? = try {
        Analysis.fromJson(JSONObject(File(dir(id), "analysis.json").readText()))
    } catch (e: Exception) {
        null
    }

    fun writeAnalysis(id: String, result: JSONObject) {
        File(dir(id), "analysis.json").writeText(result.toString())
    }

    fun readLyrics(id: String): Lyrics? = try {
        Lyrics.fromJson(JSONObject(File(dir(id), "lyrics.json").readText()))
    } catch (e: Exception) {
        null
    }

    fun writeLyrics(id: String, l: Lyrics) {
        File(dir(id), "lyrics.json").writeText(l.toJson().toString())
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
    }
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString("server", "") ?: ""
        set(v) = sp.edit().putString("server", v).apply()
    var mode: String
        get() = sp.getString("mode", "standard") ?: "standard"
        set(v) = sp.edit().putString("mode", v).apply()
    var simple: Boolean
        get() = sp.getBoolean("simple", true)
        set(v) = sp.edit().putBoolean("simple", v).apply()
    var showShapes: Boolean
        get() = sp.getBoolean("shapes", true)
        set(v) = sp.edit().putBoolean("shapes", v).apply()
    /** Chord pictures: "guitar", "piano" or "both". */
    var instrument: String
        get() = sp.getString("instrument", "guitar") ?: "guitar"
        set(v) = sp.edit().putString("instrument", v).apply()
    /** Code shown in the PC server window. Lets the app find the PC over the internet. */
    var remoteCode: String
        get() = sp.getString("remote_code", "") ?: ""
        set(v) = sp.edit().putString("remote_code", v).apply()
    /** Whisper model: "large-v3" (most accurate) or "large-v3-turbo" (faster) */
    var lyricsModel: String
        get() = sp.getString("lyrics_model", "large-v3") ?: "large-v3"
        set(v) = sp.edit().putString("lyrics_model", v).apply()
    /** Turn soft parts up before the chord model reads them (server "quiet" option). */
    var quietParts: Boolean
        get() = sp.getBoolean("quiet_parts", true)
        set(v) = sp.edit().putBoolean("quiet_parts", v).apply()
    /** Live chords sensitivity: "low", "medium" or "high". */
    var liveSensitivity: String
        get() = sp.getString("live_sens", "medium") ?: "medium"
        set(v) = sp.edit().putString("live_sens", v).apply()
    var textScale: Float
        get() = sp.getFloat("scale", 1.15f)
        set(v) = sp.edit().putFloat("scale", v).apply()
}
