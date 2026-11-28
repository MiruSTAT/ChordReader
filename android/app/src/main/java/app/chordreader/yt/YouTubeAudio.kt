package app.chordreader.yt

import android.net.Uri
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Our own YouTube downloader. Runs on the phone (phone IP = YouTube allows it).
 * 1) NewPipeExtractor reads the video page and finds the audio-only stream
 * 2) we download that stream in small pieces (YouTube slows down one big request)
 */
object YouTubeAudio {

    data class Result(val file: File, val title: String)

    private const val CHUNK = 512L * 1024

    fun download(url: String, dir: File, onProgress: (Float) -> Unit): Result {
        val info = StreamInfo.getInfo(url)
        val streams: List<AudioStream> = info.audioStreams
            .filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        if (streams.isEmpty()) throw IOException("No downloadable audio found for this video")

        // M4A plays on every Android phone; then pick the best quality
        val best = streams.sortedWith(
            compareByDescending<AudioStream> { it.format == MediaFormat.M4A }
                .thenByDescending { it.averageBitrate }
        ).first()

        val ext = if (best.format == MediaFormat.M4A) "m4a" else "webm"
        val out = File(dir, "audio.$ext")
        downloadStream(best.content, out, onProgress)
        return Result(out, info.name ?: "YouTube song")
    }

    private fun downloadStream(url: String, out: File, onProgress: (Float) -> Unit) {
        val client = OkDownloader.instance.client
        val total = Uri.parse(url).getQueryParameter("clen")?.toLongOrNull() ?: -1L

        // YouTube checks that the downloader looks like the app the link was made for
        val userAgent = when {
            YoutubeParsingHelper.isAndroidStreamingUrl(url) -> YoutubeParsingHelper.getAndroidUserAgent(null)
            YoutubeParsingHelper.isIosStreamingUrl(url) -> YoutubeParsingHelper.getIosUserAgent(null)
            YoutubeParsingHelper.isVisionOsStreamingUrl(url) -> YoutubeParsingHelper.getVisionOsUserAgent(null)
            else -> OkDownloader.USER_AGENT
        }
        val web = YoutubeParsingHelper.isWebStreamingUrl(url) ||
            YoutubeParsingHelper.isWebEmbeddedPlayerStreamingUrl(url)

        var pos = 0L
        var requestNumber = 0
        FileOutputStream(out).use { fos ->
            var done = false
            while (!done) {
                val end = pos + CHUNK - 1
                val pieceUrl = "$url&range=$pos-$end&rn=$requestNumber"
                requestNumber++
                val req = okhttp3.Request.Builder()
                    .url(pieceUrl)
                    .post(byteArrayOf(0x78, 0).toRequestBody())
                    .header("User-Agent", userAgent)
                    .header("Accept-Encoding", "identity")
                if (web) {
                    req.header("Origin", "https://www.youtube.com")
                    req.header("Referer", "https://www.youtube.com/")
                }
                client.newCall(req.build()).execute().use { resp ->
                    if (resp.code == 416) {
                        done = true
                    } else if (!resp.isSuccessful) {
                        throw IOException("YouTube refused the download (HTTP ${resp.code})")
                    } else {
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        fos.write(bytes)
                        pos += bytes.size
                        if (total > 0) onProgress((pos.toFloat() / total).coerceAtMost(1f))
                        if (bytes.size.toLong() < CHUNK || (total > 0 && pos >= total)) done = true
                    }
                }
            }
        }
        if (pos == 0L) throw IOException("The download was empty")
    }
}
