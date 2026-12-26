package stream.streammux.app.title

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.nuvio.app.features.addons.AddonHttpClientProvider
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal actual val comparesSounds = true

internal actual suspend fun soundSwells(data: ByteArray): FloatArray? = Sound.swells(data)

/** Decodes a whole sound that is in memory, only to learn where it swells. */
private object Sound {
    private const val WAIT_US = 10_000L

    suspend fun swells(data: ByteArray): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(InMemory(data))
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var loudness: Loudness? = null
            var fed = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!fed) {
                    val at = decoder.dequeueInputBuffer(0)
                    if (at >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(at)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(at, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            decoder.queueInputBuffer(at, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, WAIT_US)
                if (out < 0) continue
                if (info.size > 0) {
                    val made = decoder.outputFormat
                    val channels = made.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val heard = loudness ?: Loudness(made.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels, info.presentationTimeUs).also { loudness = it }
                    val samples = decoder.getOutputBuffer(out)!!.apply { position(info.offset); limit(info.offset + info.size) }
                        .order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                    heard.add(samples.remaining() / channels) { samples.get(it) }
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return loudness?.swells()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private class InMemory(private val data: ByteArray) : MediaDataSource() {
        override fun getSize() = data.size.toLong()
        override fun close() = Unit
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, count)
            return count
        }
    }
}

internal actual suspend fun listen(url: String, headers: Map<String, String>, heard: (event: String, data: String) -> Boolean) =
    listenWith(AddonHttpClientProvider.get(), url, headers, heard)
