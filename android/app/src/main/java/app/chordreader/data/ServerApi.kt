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

/** Talks to the chord server on Hugging Face. */
class ServerApi(baseUrl: String) {
    private val base = baseUrl.trim().trimEnd('/')

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private val quick = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** True when the server on the PC answers. */
    fun isAwake(): Boolean = try {
        quick.newCall(Request.Builder().url("$base/health").build()).execute().use { r ->
            r.isSuccessful && (r.body?.string() ?: "").contains("\"ok\"")
        }
    } catch (e: Exception) {
        false
    }

    fun submit(file: File, mode: String): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("mode", mode)
            .addFormDataPart("file", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        client.newCall(Request.Builder().url("$base/analyze").post(body).build()).execute().use { r ->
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
