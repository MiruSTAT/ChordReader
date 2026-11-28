package app.chordreader.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Talks to the chord server on the owner's PC.
 * code = connection code from the server window. It is sent with every request;
 * the PC only checks it when the request comes over the internet (Cloudflare tunnel).
 */
class ServerApi(baseUrl: String, rawCode: String = "") {
    private val code = normCode(rawCode)
    private val base = baseUrl.trim().trimEnd('/')

    private val client = shared.newBuilder()
        .addInterceptor { chain ->
            val r = chain.request()
            chain.proceed(if (code.isBlank()) r else r.newBuilder().header("X-Access-Code", code).build())
        }
        .build()

    private val quick = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    companion object {
        /** "ABCD EFGH JKMN" / "abcdefghjkmn" → "abcd-efgh-jkmn" (the form the PC uses). */
        fun normCode(c: String): String {
            val a = c.lowercase().filter { it.isLetterOrDigit() }
            return if (a.length == 12) "${a.substring(0, 4)}-${a.substring(4, 8)}-${a.substring(8)}" else a
        }

        private val shared = OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .build()

        /**
         * The PC posts its current internet address (it changes every restart) to a private
         * ntfy.sh topic named after the connection code. Returns the newest address, or null.
         */
        fun lookupTunnel(code: String): String? = try {
            val url = "https://ntfy.sh/chordreader-${normCode(code)}/json?poll=1&since=all"
            val q = shared.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
            q.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) null
                else (r.body?.string() ?: "").lines()
                    .mapNotNull { line -> try { JSONObject(line) } catch (e: Exception) { null } }
                    .filter { it.optString("event") == "message" }
                    .map { it.optString("message").trim() }
                    .lastOrNull { it.startsWith("https://") }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** HTTP status of /health (200 ok, 401 wrong code), or -1 when nothing answers. */
    fun healthStatus(): Int = try {
        quick.newCall(Request.Builder().url("$base/health").build()).execute().use { it.code }
    } catch (e: Exception) {
        -1
    }

    /** True when the server on the PC answers. */
    fun isAwake(): Boolean = try {
        quick.newCall(Request.Builder().url("$base/health").build()).execute().use { r ->
            r.isSuccessful && (r.body?.string() ?: "").contains("\"ok\"")
        }
    } catch (e: Exception) {
        false
    }

    fun submit(file: File, mode: String, quiet: Boolean = true): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("mode", mode)
            .addFormDataPart("quiet", if (quiet) "1" else "0")
            .addFormDataPart("file", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        client.newCall(Request.Builder().url("$base/analyze").post(body).build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw IOException(errorText(r.code, text))
            return JSONObject(text).getString("job_id")
        }
    }

    /** Can the PC's lyrics AI run? null = server too old to say / didn't answer. */
    fun lyricsAi(): Boolean? = try {
        quick.newCall(Request.Builder().url("$base/health").build()).execute().use { r ->
            val o = JSONObject(r.body?.string() ?: "")
            if (r.isSuccessful && o.has("lyrics_ai")) o.optBoolean("lyrics_ai") else null
        }
    } catch (e: Exception) {
        null
    }

    /**
     * source = "db" (lyrics database only: no upload, just title + length) or "ai" (AI listens to the song).
     * model = whisper model name.
     */
    fun submitLyrics(file: File?, title: String, duration: Double, source: String, model: String): String {
        val b = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("title", title)
            .addFormDataPart("duration", duration.toString())
            .addFormDataPart("source", source)
            .addFormDataPart("model", model)
        if (file != null) b.addFormDataPart("file", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
        client.newCall(Request.Builder().url("$base/lyrics").post(b.build()).build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw IOException(errorText(r.code, text))
            return JSONObject(text).getString("job_id")
        }
    }

    fun poll(jobId: String): JSONObject {
        client.newCall(Request.Builder().url("$base/job/$jobId").build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw IOException(errorText(r.code, text))
            return JSONObject(text)
        }
    }

    private fun errorText(code: Int, text: String): String = try {
        JSONObject(text).optString("detail", "Server error $code")
    } catch (e: Exception) {
        "Server error $code"
    }
}
