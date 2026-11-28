package app.chordreader.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Pull the sound out of a video file on the phone (no re-encoding, takes seconds).
 * Why: a 1080p video can be 100+ MB, the audio is only 3-5 MB -> much faster upload.
 */
object AudioExtract {

    fun extractAudio(context: Context, uri: Uri, out: File): Boolean {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    track = i
                    format = f
                    break
                }
            }
            if (track < 0 || format == null) return false
            // An .m4a file can hold AAC audio (what almost all MP4 videos use)
            if (format.getString(MediaFormat.KEY_MIME) != "audio/mp4a-latm") return false

            ex.selectTrack(track)
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dst = muxer.addTrack(format)
            muxer.start()
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buffer = ByteBuffer.allocate(maxOf(size, 1 shl 20))
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0
                info.size = ex.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.presentationTimeUs = ex.sampleTime
                info.flags = if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(dst, buffer, info)
                ex.advance()
            }
            muxer.stop()
            muxer.release()
            return out.length() > 0
        } catch (e: Exception) {
            out.delete()
            return false
        } finally {
            ex.release()
        }
    }
}
