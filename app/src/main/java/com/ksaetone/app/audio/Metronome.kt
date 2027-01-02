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
private val cachedSubdivisionClick: ShortArray by lazy(::subdivisionClick)
private val cachedMuteClick: ShortArray by lazy(::muteClick)
private val EMPTY_CLICK = ShortArray(0)

/** Beats per measure offered by the metronome. */
enum class TimeSignature(@param:StringRes val label: Int, val beats: Int) {
    TwoFour(R.string.metronome_2_4, 2),
    ThreeFour(R.string.metronome_3_4, 3),
    FourFour(R.string.metronome_4_4, 4),
    SixEight(R.string.metronome_6_8, 6),
}

/** Single step in a guitar strumming groove. */
enum class StrumStroke(val symbol: String) {
    DownAccent("\u2193"),
    Down("\u2193"),
    Up("\u2191"),
    Mute("\u2715"),
    Rest("\u00B7"),
}

/** Built-in strumming pattern presets synced to common guitar time signatures. */
enum class StrumPattern(
    @param:StringRes val label: Int,
    val timeSignature: TimeSignature?,
    val subdivisionsPerBeat: Int,
    val strokes: List<StrumStroke>,
) {
    None(R.string.strum_none, null, 1, emptyList()),
    BasicDown(
        R.string.strum_basic_down,
        TimeSignature.FourFour,
        1,
        listOf(StrumStroke.DownAccent, StrumStroke.Down, StrumStroke.Down, StrumStroke.Down),
    ),
    Campfire(
        R.string.strum_campfire,
        TimeSignature.FourFour,
        2,
        listOf(
            StrumStroke.DownAccent, StrumStroke.Rest,
            StrumStroke.Down, StrumStroke.Up,
            StrumStroke.Rest, StrumStroke.Up,
            StrumStroke.Down, StrumStroke.Up,
        ),
    ),
    RockEighths(
        R.string.strum_rock_eighths,
        TimeSignature.FourFour,
        2,
        listOf(
            StrumStroke.DownAccent, StrumStroke.Up,
            StrumStroke.Mute, StrumStroke.Up,
            StrumStroke.Down, StrumStroke.Up,
            StrumStroke.Mute, StrumStroke.Up,
        ),
    ),
    Waltz(
        R.string.strum_waltz,
        TimeSignature.ThreeFour,
        1,
        listOf(StrumStroke.DownAccent, StrumStroke.Down, StrumStroke.Down),
    ),
    BalladSixEight(
        R.string.strum_ballad_6_8,
        TimeSignature.SixEight,
        1,
        listOf(
            StrumStroke.DownAccent,
            StrumStroke.Down,
            StrumStroke.Down,
            StrumStroke.Mute,
            StrumStroke.Down,
            StrumStroke.Up,
        ),
    ),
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

/** Light, crisp click for off-beat upstrokes in strumming patterns. */
internal fun subdivisionClick(): ShortArray =
    click(fundamentalHz = 1300.0, overtoneGain = 0.25, peakAmplitude = 0.35)

/** Deterministic short percussive brush sound for muted/chuck strums. */
internal fun muteClick(): ShortArray {
    val size = METRONOME_RATE * CLICK_MILLIS / 1000
    val raw = DoubleArray(size)
    val fadeIn = METRONOME_RATE * 2 / 1000
    val fadeOut = METRONOME_RATE * 3 / 1000
    var state = 0x5EED1234L
    var loudest = 0.0
    for (i in 0 until size) {
        val t = i.toDouble() / METRONOME_RATE
        val env = exp(-t * 220.0)
        val edge = minOf(1.0, i.toDouble() / fadeIn, (size - 1 - i).toDouble() / fadeOut)
        state = state * 1664525L + 1013904223L
        val noise = ((state ushr 16) and 0xFFFFL).toDouble() / 32767.5 - 1.0
        val sample = noise * env * edge
        raw[i] = sample
        val level = abs(sample)
        if (level > loudest) loudest = level
    }
    val scale = if (loudest > 0.0) 0.50 * Short.MAX_VALUE / loudest else 0.0
    return ShortArray(size) { i -> (raw[i] * scale).toInt().toShort() }
}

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
 * delays. Returns the 0-based beat or strum-step index that began during each chunk, or -1.
 */
internal class MetronomeWave(
    private val accent: ShortArray = cachedAccentClick,
    private val beat: ShortArray = cachedBeatClick,
    private val subdivision: ShortArray = cachedSubdivisionClick,
    private val mute: ShortArray = cachedMuteClick,
) {
    private var samplesUntilNextStep = 0.0
    private var stepIndex = 0
    private var firstStep = true
    private var activeClick = EMPTY_CLICK
    private var clickOffset = 0

    fun fill(
        output: ShortArray,
        bpm: Int,
        beatsPerMeasure: Int,
        pattern: StrumPattern = StrumPattern.None,
    ): Int {
        val clampedBpm = bpm.coerceIn(MIN_BPM, MAX_BPM)
        val usePattern = pattern != StrumPattern.None && pattern.strokes.isNotEmpty()
        val stepCount = if (usePattern) pattern.strokes.size else beatsPerMeasure.coerceAtLeast(1)
        val subdivisions = if (usePattern) pattern.subdivisionsPerBeat else 1
        val period = samplesPerBeat(clampedBpm) / subdivisions
        if (!firstStep && samplesUntilNextStep > period) {
            // Speeding up takes effect on the next chunk instead of waiting out the old slow beat.
            samplesUntilNextStep = period
        }
        var startedStep = -1
        for (i in output.indices) {
            if (samplesUntilNextStep <= 0.0) {
                stepIndex = if (firstStep) {
                    0
                } else if (stepIndex + 1 >= stepCount) {
                    0
                } else {
                    stepIndex + 1
                }
                firstStep = false
                activeClick = if (usePattern) {
                    when (pattern.strokes[stepIndex]) {
                        StrumStroke.DownAccent -> accent
                        StrumStroke.Down -> beat
                        StrumStroke.Up -> subdivision
                        StrumStroke.Mute -> mute
                        StrumStroke.Rest -> EMPTY_CLICK
                    }
                } else {
                    if (stepIndex == 0) accent else beat
                }
                clickOffset = 0
                startedStep = stepIndex
                samplesUntilNextStep += period
                if (samplesUntilNextStep < 1.0) samplesUntilNextStep = period
            }
            output[i] = if (clickOffset < activeClick.size) {
                activeClick[clickOffset++]
            } else {
                0
            }
            samplesUntilNextStep -= 1.0
        }
        return startedStep
    }
}

/**
 * Plays metronome clicks or strumming pattern steps until cancelled and emits each 0-based
 * step index as it starts.
 */
fun metronomeSteps(
    bpm: () -> Int,
    beatsPerMeasure: () -> Int,
    pattern: () -> StrumPattern = { StrumPattern.None },
): Flow<Int> = flow {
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
            val startedStep = wave.fill(chunk, bpm(), beatsPerMeasure(), pattern())
            if (startedStep >= 0) emit(startedStep)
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

/** Plays metronome clicks until cancelled and emits each 0-based beat index as it starts. */
fun metronomeBeats(bpm: () -> Int, beatsPerMeasure: () -> Int): Flow<Int> =
    metronomeSteps(bpm, beatsPerMeasure)

private const val TAG = "Metronome"
