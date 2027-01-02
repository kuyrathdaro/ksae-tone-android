package com.ksaetone.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.ksaetone.app.tuner.GuitarType
import com.ksaetone.app.tuner.STANDARD_A4
import com.ksaetone.app.tuner.noteFrequency
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.log2

/** Asset folder where optional real recorded guitar plucks can be placed. */
const val GUITAR_SOUNDS_FOLDER = "guitar_sounds"

/** Maximum pitch-shift distance in semitones before falling back to physical modeling. */
internal const val MAX_SHIFT_SEMITONES = 12.0

private const val MAX_SAMPLE_SECONDS = 8
private const val SILENCE_THRESHOLD = 0.002f
private const val SAMPLE_FADE_OUT_MILLIS = 15
private const val EXTRACTOR_TIMEOUT_US = 5_000L
private const val TAG = "GuitarSampleBank"

private val SUPPORTED_EXTENSIONS = setOf("wav", "ogg", "m4a", "mp3", "flac")
private val NOTE_PATTERN = Regex("^([A-Ga-g])([#bSs]?)(-?\\d)$")
private val appContext = AtomicReference<Context?>(null)
private val sampleBankLock = Any()

@Volatile
private var cachedSampleBank: GuitarSampleBank? = null

@Volatile
private var sampleBankLoaded = false

/** Stores application context so guitar samples load lazily off the main thread on first sound. */
fun initGuitarSamples(context: Context) {
    appContext.set(context.applicationContext)
}

/** Returns the lazily loaded sample bank from `assets/guitar_sounds/`, or null if none exist. */
internal fun activeSampleBank(): GuitarSampleBank? {
    if (sampleBankLoaded) return cachedSampleBank
    return synchronized(sampleBankLock) {
        if (sampleBankLoaded) return@synchronized cachedSampleBank
        val context = appContext.get() ?: return@synchronized null
        sampleBankLoaded = true
        val bank = try {
            loadSampleBank(context)
        } catch (e: Exception) {
            Log.w(TAG, "Could not load guitar samples", e)
            null
        }
        cachedSampleBank = bank
        bank
    }
}

internal data class SampleDescriptor(
    val type: GuitarType?,
    val midiNote: Int,
    val extension: String,
)

internal data class GuitarSample(val midiNote: Int, val samples: FloatArray)

/**
 * Parses filenames such as `acoustic_E2.wav`, `acoustic_40.ogg`, `electric-Fs3.m4a`, or `A2.wav`.
 * Files without an `acoustic`/`electric` prefix act as shared fallback samples.
 */
internal fun parseSampleFileName(fileName: String): SampleDescriptor? {
    val dot = fileName.lastIndexOf('.')
    if (dot <= 0 || dot == fileName.lastIndex) return null
    val extension = fileName.substring(dot + 1).lowercase()
    if (extension !in SUPPORTED_EXTENSIONS) return null
    val base = fileName.substring(0, dot)
    val (type, pitchToken) = when {
        base.startsWith("acoustic_", ignoreCase = true) ||
            base.startsWith("acoustic-", ignoreCase = true) ->
            GuitarType.Acoustic to base.substring(9)

        base.startsWith("electric_", ignoreCase = true) ||
            base.startsWith("electric-", ignoreCase = true) ->
            GuitarType.Electric to base.substring(9)

        else -> null to base
    }
    val midi = parsePitchToken(pitchToken) ?: return null
    return SampleDescriptor(type = type, midiNote = midi, extension = extension)
}

private fun parsePitchToken(token: String): Int? {
    token.toIntOrNull()?.let { midi ->
        return midi.takeIf { it in 24..96 }
    }
    val match = NOTE_PATTERN.matchEntire(token) ?: return null
    val base = when (match.groupValues[1].uppercaseChar()) {
        'C' -> 0
        'D' -> 2
        'E' -> 4
        'F' -> 5
        'G' -> 7
        'A' -> 9
        'B' -> 11
        else -> return null
    }
    val accidental = when (match.groupValues[2].lowercaseCharOrNull()) {
        '#', 's' -> 1
        'b' -> -1
        else -> 0
    }
    val octave = match.groupValues[3].toIntOrNull() ?: return null
    val midi = (octave + 1) * 12 + base + accidental
    return midi.takeIf { it in 24..96 }
}

private fun String.lowercaseCharOrNull(): Char? =
    if (isEmpty()) null else this[0].lowercaseChar()

/**
 * Pure Kotlin WAV decoder supporting PCM 16-bit, PCM 24-bit, and IEEE float 32-bit, mono or
 * multi-channel. Resamples to [targetRate], trims leading silence, and normalizes peak to 1.
 */
internal fun decodeWav(bytes: ByteArray, targetRate: Int = TONE_RATE): FloatArray? {
    if (bytes.size < 44 || targetRate <= 0) return null
    if (!asciiEquals(bytes, 0, "RIFF") || !asciiEquals(bytes, 8, "WAVE")) return null
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var audioFormat = 0
    var channels = 0
    var sampleRate = 0
    var bitsPerSample = 0
    var dataOffset = -1
    var dataSize = 0
    var offset = 12
    while (offset + 8 <= bytes.size) {
        val chunkSize = buffer.getInt(offset + 4).toLong() and 0xFFFFFFFFL
        val chunkData = offset + 8
        if (chunkData.toLong() + chunkSize > bytes.size.toLong()) return null
        when {
            asciiEquals(bytes, offset, "fmt ") && chunkSize >= 16L -> {
                audioFormat = buffer.getShort(chunkData).toInt() and 0xFFFF
                channels = buffer.getShort(chunkData + 2).toInt() and 0xFFFF
                sampleRate = buffer.getInt(chunkData + 4)
                bitsPerSample = buffer.getShort(chunkData + 14).toInt() and 0xFFFF
            }

            asciiEquals(bytes, offset, "data") -> {
                dataOffset = chunkData
                dataSize = chunkSize.toInt()
            }
        }
        val next = chunkData.toLong() + chunkSize + (chunkSize and 1L)
        if (next > bytes.size.toLong()) break
        offset = next.toInt()
    }
    if (dataOffset < 0 || dataSize <= 0 || channels !in 1..8 || sampleRate <= 0) return null
    val bytesPerSample = bitsPerSample / 8
    val isPcm16 = audioFormat == 1 && bitsPerSample == 16
    val isPcm24 = audioFormat == 1 && bitsPerSample == 24
    val isFloat32 = audioFormat == 3 && bitsPerSample == 32
    if (!isPcm16 && !isPcm24 && !isFloat32) return null

    val frameBytes = channels * bytesPerSample
    val maxFrames = sampleRate * MAX_SAMPLE_SECONDS
    val frameCount = minOf(dataSize / frameBytes, maxFrames)
    if (frameCount <= 0) return null

    val mono = FloatArray(frameCount) { frame ->
        var sum = 0f
        val framePos = dataOffset + frame * frameBytes
        for (ch in 0 until channels) {
            val pos = framePos + ch * bytesPerSample
            sum += when {
                isPcm16 -> buffer.getShort(pos) / 32768f

                isPcm24 -> {
                    val sample = (bytes[pos].toInt() and 0xFF) or
                        ((bytes[pos + 1].toInt() and 0xFF) shl 8) or
                        (bytes[pos + 2].toInt() shl 16)
                    sample / 8_388_608f
                }

                else -> buffer.getFloat(pos).let { if (it.isFinite()) it else 0f }
            }
        }
        sum / channels
    }
    val resampled = if (sampleRate == targetRate) {
        mono
    } else {
        val resampler = Resampler(sampleRate, targetRate)
        val body = resampler.process(mono)
        val tail = resampler.finish()
        FloatArray(body.size + tail.size).also { out ->
            body.copyInto(out, 0)
            tail.copyInto(out, body.size)
        }
    }
    return trimAndNormalize(resampled, targetRate)
}

private fun asciiEquals(bytes: ByteArray, offset: Int, text: String): Boolean {
    if (offset + text.length > bytes.size) return false
    for (i in text.indices) {
        if (bytes[offset + i].toInt() != text[i].code) return false
    }
    return true
}

private fun trimAndNormalize(samples: FloatArray, sampleRate: Int): FloatArray? {
    val firstLoud = samples.indexOfFirst { abs(it) >= SILENCE_THRESHOLD }
    if (firstLoud < 0) return null
    val leadIn = sampleRate / 1000
    val start = (firstLoud - leadIn).coerceAtLeast(0)
    val maxLength = sampleRate * MAX_SAMPLE_SECONDS
    val end = minOf(samples.size, start + maxLength)
    val trimmed = if (start == 0 && end == samples.size) samples else samples.copyOfRange(start, end)
    var peak = 0f
    for (value in trimmed) {
        val level = abs(value)
        if (level.isFinite() && level > peak) peak = level
    }
    if (peak <= 0f) return null
    val invPeak = 1f / peak
    for (i in trimmed.indices) trimmed[i] *= invPeak
    return trimmed
}

/** Multi-sample guitar bank that pitch-shifts the closest recorded pluck to any requested note. */
internal class GuitarSampleBank(
    acoustic: List<GuitarSample>,
    electric: List<GuitarSample>,
) {
    private val acousticSamples = acoustic.sortedBy { it.midiNote }
    private val electricSamples = electric.sortedBy { it.midiNote }

    fun hasSamples(type: GuitarType): Boolean = samplesFor(type).isNotEmpty()

    fun findNearest(frequency: Double, type: GuitarType): GuitarSample? {
        if (frequency <= 0.0 || !frequency.isFinite()) return null
        val list = samplesFor(type)
        if (list.isEmpty()) return null
        val targetMidi = 69.0 + 12.0 * log2(frequency / STANDARD_A4)
        val nearest = list.minBy { abs(it.midiNote - targetMidi) }
        return nearest.takeIf { abs(it.midiNote - targetMidi) <= MAX_SHIFT_SEMITONES }
    }

    /** Mixes the nearest pitch-shifted sample into [target] using Catmull-Rom interpolation. */
    fun addPluck(
        target: DoubleArray,
        start: Int,
        frequency: Double,
        type: GuitarType,
        fadeInSamples: Double = 200.0,
    ): Boolean {
        val sample = findNearest(frequency, type) ?: return false
        val src = sample.samples
        if (src.size < 4 || start >= target.size) return false
        val step = frequency / noteFrequency(sample.midiNote, STANDARD_A4)
        val fadeOutSamples = (TONE_RATE * SAMPLE_FADE_OUT_MILLIS / 1000).toDouble()
        val lastIdx = src.lastIndex
        for (i in start until target.size) {
            val pos = (i - start) * step
            val idx = pos.toInt()
            if (idx >= lastIdx) break
            val frac = pos - idx
            val p0 = src[(idx - 1).coerceAtLeast(0)].toDouble()
            val p1 = src[idx].toDouble()
            val p2 = src[idx + 1].toDouble()
            val p3 = src[(idx + 2).coerceAtMost(lastIdx)].toDouble()
            val a0 = -0.5 * p0 + 1.5 * p1 - 1.5 * p2 + 0.5 * p3
            val a1 = p0 - 2.5 * p1 + 2.0 * p2 - 0.5 * p3
            val a2 = -0.5 * p0 + 0.5 * p2
            val a3 = p1
            val value = ((a0 * frac + a1) * frac + a2) * frac + a3
            val attack = if (fadeInSamples > 0.0) minOf(1.0, (i - start) / fadeInSamples) else 1.0
            val remaining = (lastIdx - pos) / step
            val tail = if (remaining < fadeOutSamples) {
                (remaining / fadeOutSamples).coerceAtLeast(0.0)
            } else {
                1.0
            }
            target[i] += value * attack * tail
        }
        return true
    }

    private fun samplesFor(type: GuitarType): List<GuitarSample> = when (type) {
        GuitarType.Acoustic -> acousticSamples
        GuitarType.Electric -> electricSamples
    }
}

private fun loadSampleBank(context: Context): GuitarSampleBank? {
    val files = context.assets.list(GUITAR_SOUNDS_FOLDER).orEmpty()
    if (files.isEmpty()) return null
    val acoustic = mutableListOf<GuitarSample>()
    val electric = mutableListOf<GuitarSample>()
    val shared = mutableListOf<GuitarSample>()
    for (name in files) {
        val descriptor = parseSampleFileName(name) ?: continue
        val path = "$GUITAR_SOUNDS_FOLDER/$name"
        val decoded = try {
            if (descriptor.extension == "wav") {
                context.assets.open(path).use { decodeWav(it.readBytes(), TONE_RATE) }
            } else {
                decodeCompressedAsset(context, path)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Skipping unreadable sample $path", e)
            null
        } ?: continue
        val entry = GuitarSample(descriptor.midiNote, decoded)
        when (descriptor.type) {
            GuitarType.Acoustic -> acoustic += entry
            GuitarType.Electric -> electric += entry
            null -> shared += entry
        }
    }
    val finalAcoustic = acoustic.ifEmpty { shared }
    val finalElectric = electric.ifEmpty { shared }
    if (finalAcoustic.isEmpty() && finalElectric.isEmpty()) return null
    return GuitarSampleBank(finalAcoustic, finalElectric)
}

private fun decodeCompressedAsset(context: Context, assetPath: String): FloatArray? {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    return try {
        context.assets.openFd(assetPath).use { afd ->
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        }
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: return null
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var channels = 0
        var rate = 0
        var isFloat = false
        val maxSize = MAX_SAMPLE_SECONDS * TONE_RATE
        var out = FloatArray(TONE_RATE * 2)
        var size = 0
        var resampler: Resampler? = null
        var resamplerRate = 0
        fun readFormat(mediaFormat: MediaFormat) {
            channels = mediaFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            rate = mediaFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            isFloat = mediaFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                mediaFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        }
        fun append(chunk: FloatArray) {
            if (chunk.isEmpty() || size >= maxSize) return
            val keep = minOf(chunk.size, maxSize - size)
            if (size + keep > out.size) {
                out = out.copyOf(minOf(maxSize, maxOf(size + keep, out.size * 2)))
            }
            chunk.copyInto(out, size, 0, keep)
            size += keep
        }
        while (true) {
            var progressed = false
            if (!inputDone) {
                val inputIndex = codec.dequeueInputBuffer(0L)
                if (inputIndex >= 0) {
                    progressed = true
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: continue
                    val read = extractor.readSampleData(inputBuffer, 0)
                    if (read < 0) {
                        inputDone = true
                        codec.queueInputBuffer(
                            inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, read, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outputIndex = codec.dequeueOutputBuffer(
                info,
                if (progressed) 0L else EXTRACTOR_TIMEOUT_US,
            )
            if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                readFormat(codec.outputFormat)
                continue
            }
            if (outputIndex < 0) continue
            if (info.size > 0) {
                if (channels == 0) readFormat(codec.getOutputFormat(outputIndex))
                val bytes = codec.getOutputBuffer(outputIndex)
                if (bytes != null && channels > 0 && rate > 0) {
                    bytes.position(info.offset).limit(info.offset + info.size)
                    val mono = toMono(bytes, channels, isFloat)
                    if (rate != resamplerRate) {
                        resampler?.let { append(it.finish()) }
                        resampler = if (rate == TONE_RATE) null else Resampler(rate, TONE_RATE)
                        resamplerRate = rate
                    }
                    val active = resampler
                    append(if (active == null) mono else active.process(mono))
                }
            }
            codec.releaseOutputBuffer(outputIndex, false)
            if (size >= maxSize || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                break
            }
        }
        resampler?.let { append(it.finish()) }
        if (size == 0) null else trimAndNormalize(out.copyOf(size), TONE_RATE)
    } finally {
        codec?.release()
        extractor.release()
    }
}
