package com.ksaetone.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.annotation.StringRes
import com.ksaetone.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

const val METRONOME_RATE = 44_100
const val MIN_BPM = 30
const val MAX_BPM = 240
const val DEFAULT_BPM = 120

private const val CLICK_MILLIS = 30
private const val CHUNK_SAMPLES = 1024

private val cachedAccentClick: ShortArray by lazy(::accentClick)
private val cachedBeatClick: ShortArray by lazy(::beatClick)

/** Beats per measure offered by the metronome. */
enum class TimeSignature(@param:StringRes val label: Int, val beats: Int) {
    TwoFour(R.string.metronome_2_4, 2),
    ThreeFour(R.string.metronome_3_4, 3),
    FourFour(R.string.metronome_4_4, 4),
    SixEight(R.string.metronome_6_8, 6),
}

/** Estimates BPM from the spacing of recent taps, resetting after a pause. */
class TapTempo(
    private val maxTaps: Int = 5,
    private val resetAfterMillis: Long = 2_500L,
) {
    private val taps = ArrayDeque<Long>()

    fun tap(nowMillis: Long): Int? {
        val last = taps.lastOrNull()
        if (last != null && (nowMillis <= last || nowMillis - last > resetAfterMillis)) {
            taps.clear()
        }
        taps.addLast(nowMillis)
        while (taps.size > maxTaps) taps.removeFirst()
        if (taps.size < 2) return null
        val span = taps.last() - taps.first()
        if (span <= 0L) return null
        val averageInterval = span.toDouble() / (taps.size - 1)
        return (60_000.0 / averageInterval).roundToInt().coerceIn(MIN_BPM, MAX_BPM)
    }

    fun reset() {
        taps.clear()
    }
}

internal const val DIAL_START_DEG = 120f
internal const val DIAL_SWEEP_DEG = 300f
internal val DIAL_MARKS = listOf(30, 75, 135, 195, 240)

/** Maps [bpm] in `MIN_BPM..MAX_BPM` onto the dial arc angle in degrees (clockwise from 3 o'clock). */
internal fun bpmToDialAngle(bpm: Int): Float {
    val clamped = bpm.coerceIn(MIN_BPM, MAX_BPM)
    return DIAL_START_DEG + (clamped - MIN_BPM).toFloat() / (MAX_BPM - MIN_BPM) * DIAL_SWEEP_DEG
}

/** Converts a pointer offset `(dx, dy)` from the dial center into the clamped BPM on the arc. */
internal fun dialOffsetToBpm(dx: Float, dy: Float): Int {
    val rawDeg = (Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0
    val fromStart = (rawDeg - DIAL_START_DEG + 360.0) % 360.0
    val clampedDeg = if (fromStart > DIAL_SWEEP_DEG) {
        if (fromStart < 330.0) DIAL_SWEEP_DEG.toDouble() else 0.0
    } else {
        fromStart
    }
    val fraction = clampedDeg / DIAL_SWEEP_DEG
    return (MIN_BPM + fraction * (MAX_BPM - MIN_BPM)).roundToInt().coerceIn(MIN_BPM, MAX_BPM)
}

/** Exact sample count between beats at [bpm], kept fractional to avoid drift. */
internal fun samplesPerBeat(bpm: Int): Double =
    METRONOME_RATE * 60.0 / bpm.coerceIn(MIN_BPM, MAX_BPM)

/** Higher, louder woodblock click for beat 1 of a measure. */
internal fun accentClick(): ShortArray =
    click(fundamentalHz = 1500.0, overtoneGain = 0.35, peakAmplitude = 0.85)

/** Softer, lower woodblock click for the remaining beats of a measure. */
internal fun beatClick(): ShortArray =
    click(fundamentalHz = 1000.0, overtoneGain = 0.30, peakAmplitude = 0.60)

private fun click(fundamentalHz: Double, overtoneGain: Double, peakAmplitude: Double): ShortArray {
    val size = METRONOME_RATE * CLICK_MILLIS / 1000
    val raw = DoubleArray(size)
    val fadeIn = METRONOME_RATE * 2 / 1000
    val fadeOut = METRONOME_RATE * 3 / 1000
    var loudest = 0.0
    for (i in 0 until size) {
        val t = i.toDouble() / METRONOME_RATE
        val env = exp(-t * 140.0)
        // Smooth edges so the click starts and ends cleanly at zero.
        val edge = minOf(1.0, i.toDouble() / fadeIn, (size - 1 - i).toDouble() / fadeOut)
        val tone = sin(2.0 * PI * fundamentalHz * t) +
            overtoneGain * sin(2.0 * PI * fundamentalHz * 2.0 * t)
        val sample = tone * env * edge
        raw[i] = sample
        val level = abs(sample)
        if (level > loudest) loudest = level
    }
    val scale = if (loudest > 0.0) peakAmplitude * Short.MAX_VALUE / loudest else 0.0
    return ShortArray(size) { i -> (raw[i] * scale).toInt().toShort() }
}

/**
 * Generates sample-counted metronome audio chunks so tempo timing does not drift with coroutine
 * delays. Returns the beat index (0-based) that began during each chunk, or -1 if none did.
 */
internal class MetronomeWave(
    private val accent: ShortArray = cachedAccentClick,
    private val beat: ShortArray = cachedBeatClick,
) {
    private var samplesUntilNextBeat = 0.0
    private var beatIndex = 0
    private var firstBeat = true
    private var activeClick = ShortArray(0)
    private var clickOffset = 0

    fun fill(output: ShortArray, bpm: Int, beatsPerMeasure: Int): Int {
        val clampedBpm = bpm.coerceIn(MIN_BPM, MAX_BPM)
        val measureBeats = beatsPerMeasure.coerceAtLeast(1)
        val period = samplesPerBeat(clampedBpm)
        if (!firstBeat && samplesUntilNextBeat > period) {
            // Speeding up takes effect on the next chunk instead of waiting out the old slow beat.
            samplesUntilNextBeat = period
        }
        var startedBeat = -1
        for (i in output.indices) {
            if (samplesUntilNextBeat <= 0.0) {
                beatIndex = if (firstBeat) {
                    0
                } else if (beatIndex + 1 >= measureBeats) {
                    0
                } else {
                    beatIndex + 1
                }
                firstBeat = false
                activeClick = if (beatIndex == 0) accent else beat
                clickOffset = 0
                startedBeat = beatIndex
                samplesUntilNextBeat += period
                if (samplesUntilNextBeat < 1.0) samplesUntilNextBeat = period
            }
            output[i] = if (clickOffset < activeClick.size) {
                activeClick[clickOffset++]
            } else {
                0
            }
            samplesUntilNextBeat -= 1.0
        }
        return startedBeat
    }
}

/** Plays metronome clicks until cancelled and emits each 0-based beat index as it starts. */
fun metronomeBeats(bpm: () -> Int, beatsPerMeasure: () -> Int): Flow<Int> = flow {
    val minBuffer = AudioTrack.getMinBufferSize(
        METRONOME_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )
    if (minBuffer <= 0) {
        Log.w(TAG, "AudioTrack rejected metronome format: $minBuffer")
        return@flow
    }
    val bufferBytes = maxOf(minBuffer, CHUNK_SAMPLES * 2 * Short.SIZE_BYTES)
    val track = try {
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(METRONOME_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferBytes)
            .build()
    } catch (e: UnsupportedOperationException) {
        Log.w(TAG, "Could not start metronome audio", e)
        return@flow
    }
    if (track.state != AudioTrack.STATE_INITIALIZED) {
        Log.w(TAG, "Metronome AudioTrack did not initialize")
        track.release()
        return@flow
    }
    try {
        track.play()
        val chunk = ShortArray(CHUNK_SAMPLES)
        val wave = MetronomeWave()
        while (currentCoroutineContext().isActive) {
            val startedBeat = wave.fill(chunk, bpm(), beatsPerMeasure())
            if (startedBeat >= 0) emit(startedBeat)
            val written = track.write(chunk, 0, chunk.size)
            if (written < 0) {
                Log.w(TAG, "Metronome write failed: $written")
                break
            }
        }
    } finally {
        runCatching {
            track.pause()
            track.flush()
        }
        track.release()
    }
}.flowOn(Dispatchers.Default).conflate()

private const val TAG = "Metronome"
