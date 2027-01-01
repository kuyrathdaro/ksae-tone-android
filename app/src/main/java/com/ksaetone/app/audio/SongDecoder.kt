package com.ksaetone.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class SongTooLongException : IOException("Song is longer than $MAX_SONG_MINUTES minutes")

/** Songs are held in memory whole, so their length needs a limit. */
const val MAX_SONG_MINUTES = 10

/** Decodes any audio file the phone can play. */
class SongDecoder(private val context: Context) {

    /** Returns the whole song as mono samples from -1 to 1 at [sampleRate]. */
    suspend fun decode(uri: Uri, sampleRate: Int): FloatArray = withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IOException("No audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val maxSize = MAX_SONG_MINUTES * 60 * sampleRate
            val initialCapacity = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                val durationUs = format.getLong(MediaFormat.KEY_DURATION)
                ((durationUs / 1_000_000.0 + 1.0) * sampleRate).toInt().coerceIn(sampleRate, maxSize)
            } else {
                sampleRate * 60
            }
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            drain(extractor, codec, SongBuffer(sampleRate, initialCapacity)) { ensureActive() }
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    private fun drain(
        extractor: MediaExtractor,
        codec: MediaCodec,
        song: SongBuffer,
        checkCancelled: () -> Unit,
    ): FloatArray {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var channels = 0
        var rate = 0
        var isFloat = false
        fun readFormat(format: MediaFormat) {
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            isFloat = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        }
        while (true) {
            checkCancelled()
            var progressed = false
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(0L)
                if (index >= 0) {
                    progressed = true
                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        inputDone = true
                        codec.queueInputBuffer(
                            index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, if (progressed) 0L else TIMEOUT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // The decoder's own format, because the file's can differ (HE-AAC doubles the rate).
                readFormat(codec.outputFormat)
                continue
            }
            if (index < 0) continue
            if (info.size > 0) {
                if (channels == 0) readFormat(codec.getOutputFormat(index))
                val bytes = codec.getOutputBuffer(index)!!
                bytes.position(info.offset).limit(info.offset + info.size)
                song.add(toMono(bytes, channels, isFloat), rate)
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return song.finish()
        }
    }

    private companion object {
        const val TIMEOUT_US = 5_000L
    }
}

/** Averages the channels of interleaved 16-bit or float PCM. */
internal fun toMono(bytes: ByteBuffer, channels: Int, isFloat: Boolean): FloatArray {
    bytes.order(ByteOrder.nativeOrder())
    if (isFloat) {
        val samples = bytes.asFloatBuffer()
        return FloatArray(samples.remaining() / channels) {
            var sum = 0f
            repeat(channels) { sum += samples.get() }
            sum / channels
        }
    }
    val samples = bytes.asShortBuffer()
    return FloatArray(samples.remaining() / channels) {
        var sum = 0f
        repeat(channels) { sum += samples.get() }
        sum / channels / 32768f
    }
}

/** Collects decoded audio at one sample rate. */
internal class SongBuffer(
    private val sampleRate: Int,
    initialCapacity: Int = sampleRate * 60,
) {
    private val maxSize = MAX_SONG_MINUTES * 60 * sampleRate
    private var samples = FloatArray(initialCapacity.coerceIn(1, maxSize))
    private var size = 0
    private var inputRate = 0
    private var resampler: Resampler? = null

    fun add(mono: FloatArray, rate: Int) {
        if (rate != inputRate) {
            resampler?.let { append(it.finish()) }
            resampler = if (rate == sampleRate) null else Resampler(rate, sampleRate)
            inputRate = rate
        }
        val active = resampler
        if (active == null) {
            append(mono)
        } else {
            append(active.process(mono))
        }
    }

    fun finish(): FloatArray {
        resampler?.let { append(it.finish()) }
        if (size == 0) throw IOException("The file has no audio")
        return if (size == samples.size) samples else samples.copyOf(size)
    }

    private fun append(more: FloatArray) {
        if (size + more.size > maxSize) throw SongTooLongException()
        if (size + more.size > samples.size) {
            samples = samples.copyOf(minOf(maxSize, maxOf(size + more.size, samples.size * 2)))
        }
        more.copyInto(samples, size)
        size += more.size
    }
}
