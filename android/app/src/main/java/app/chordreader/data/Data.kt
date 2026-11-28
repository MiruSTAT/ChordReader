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
    val edits: Map<Int, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("source", source); put("audio", audio)
        put("created", created); put("key", key); put("bpm", bpm)
        put("transpose", transpose); put("capo", capo)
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
                edits = edits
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

    fun readAnalysis(id: String): Analysis? = try {
        Analysis.fromJson(JSONObject(File(dir(id), "analysis.json").readText()))
    } catch (e: Exception) {
        null
    }

    fun writeAnalysis(id: String, result: JSONObject) {
        File(dir(id), "analysis.json").writeText(result.toString())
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
    var textScale: Float
        get() = sp.getFloat("scale", 1.15f)
        set(v) = sp.edit().putFloat("scale", v).apply()
}
