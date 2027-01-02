package com.ksaetone.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.ksaetone.app.tuner.GuitarType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal const val TONE_RATE = 44_100
private const val TONE_MILLIS = 1200
private const val STRUM_MILLIS = 2200
private const val STRUM_STEP_MILLIS = 45
private const val CHIME_MILLIS = 600
private const val CHIME_STEP_SECONDS = 0.09
private const val SCALE_STEP_MILLIS = 240
private const val SCALE_TAIL_MILLIS = 750
private const val MAX_CACHED_TONES = 24
private val CHIME_NOTES = doubleArrayOf(1318.5, 1975.5)

// Sound leaves the speaker, and reaches the microphone, a little after it was written.
private const val TAIL_MILLIS = 300

private val cachedChime: ShortArray by lazy(::chime)
private val toneCacheLock = Any()
private val cachedReferenceTones =
    object : LinkedHashMap<Pair<Double, GuitarType>, ShortArray>(MAX_CACHED_TONES, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<Double, GuitarType>, ShortArray>?,
        ) = size > MAX_CACHED_TONES
    }

private fun cachedReferenceTone(frequency: Double, type: GuitarType): ShortArray {
    val bank = activeSampleBank()
    val key = frequency to type
    return synchronized(toneCacheLock) {
        cachedReferenceTones.getOrPut(key) { referenceTone(frequency, type, bank) }
    }
}

/** Plays a plucked note of [frequency] Hz for [type] and returns once it can no longer be heard. */
suspend fun playReferenceTone(frequency: Double, type: GuitarType = GuitarType.Acoustic) =
    play { cachedReferenceTone(frequency, type) }

/** Plays a slow strum over strings of these [frequencies] for [type], returning once it ends. */
suspend fun playStrum(frequencies: List<Double>, type: GuitarType = GuitarType.Acoustic) =
    play { strum(frequencies, type, activeSampleBank()) }

/** Plays an ascending scale of [frequencies] Hz for [type] and returns once the last note fades. */
suspend fun playScale(frequencies: List<Double>, type: GuitarType = GuitarType.Acoustic) =
    play { scaleSequence(frequencies, type, activeSampleBank()) }

/** Plays a short bell and returns once it can no longer be heard. */
suspend fun playChime() = play { cachedChime }

private suspend fun play(sound: () -> ShortArray) = withContext(Dispatchers.Default) {
    val samples = sound()
    if (samples.isEmpty()) return@withContext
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
                    .setSampleRate(TONE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
    } catch (e: UnsupportedOperationException) {
        // Tuning works without the sounds.
        Log.w("TunerSounds", "Could not play the sound", e)
        return@withContext
    }
    try {
        val written = track.write(samples, 0, samples.size)
        if (written != samples.size || track.state != AudioTrack.STATE_INITIALIZED) {
            Log.w("TunerSounds", "Could not load the sound: $written")
            return@withContext
        }
        track.play()
        delay(samples.size * 1000L / TONE_RATE + TAIL_MILLIS)
    } finally {
        track.release()
    }
}

/** Two rising notes, far above any guitar string. */
internal fun chime(): ShortArray {
    val size = TONE_RATE * CHIME_MILLIS / 1000
    val samples = DoubleArray(size)
    val attackStep = exp(-800.0 / TONE_RATE)
    val decayStep = exp(-14.0 / TONE_RATE)
    val stepSamples = (TONE_RATE * CHIME_STEP_SECONDS).toInt()
    for (index in CHIME_NOTES.indices) {
        val start = index * stepSamples
        val omega = 2.0 * PI * CHIME_NOTES[index] / TONE_RATE
        val cosStep = cos(omega)
        val sinStep = sin(omega)
        var s = 0.0
        var c = 1.0
        // Rises within a few milliseconds, since a sudden start would click.
        var attack = 1.0
        var decay = 1.0
        for (i in start until size) {
            samples[i] += (1.0 - attack) * decay * s
            val nextS = s * cosStep + c * sinStep
            c = c * cosStep - s * sinStep
            s = nextS
            attack *= attackStep
            decay *= decayStep
        }
    }
    return ShortArray(size) { i -> (samples[i] * 0.35 * Short.MAX_VALUE).toInt().toShort() }
}

/** One plucked note after another, all ringing together. */
internal fun strum(
    frequencies: List<Double>,
    type: GuitarType = GuitarType.Acoustic,
    sampleBank: GuitarSampleBank? = null,
): ShortArray {
    val size = TONE_RATE * STRUM_MILLIS / 1000
    val sound = DoubleArray(size)
    frequencies.forEachIndexed { index, frequency ->
        val start = index * STRUM_STEP_MILLIS * TONE_RATE / 1000
        addGuitarPluck(sound, start, frequency, type, sampleBank, fadeInSamples = 200.0)
    }
    // The loudest moment depends on the chord, and must not clip.
    val loudest = sound.maxOf { abs(it) }.coerceAtLeast(1e-9)
    val fade = TONE_RATE / 10
    return ShortArray(size) { i ->
        val edge = minOf(1.0, (size - 1 - i).toDouble() / fade)
        (sound[i] / loudest * edge * 0.8 * Short.MAX_VALUE).toInt().toShort()
    }
}

/** Ascending plucked scale notes ringing smoothly into the next note. */
internal fun scaleSequence(
    frequencies: List<Double>,
    type: GuitarType = GuitarType.Acoustic,
    sampleBank: GuitarSampleBank? = null,
): ShortArray {
    if (frequencies.isEmpty()) return ShortArray(0)
    val totalMillis = (frequencies.size - 1) * SCALE_STEP_MILLIS + SCALE_TAIL_MILLIS
    val size = TONE_RATE * totalMillis / 1000
    val sound = DoubleArray(size)
    frequencies.forEachIndexed { index, frequency ->
        val start = index * SCALE_STEP_MILLIS * TONE_RATE / 1000
        addGuitarPluck(sound, start, frequency, type, sampleBank, fadeInSamples = 200.0)
    }
    val loudest = sound.maxOf { abs(it) }.coerceAtLeast(1e-9)
    val fade = TONE_RATE / 10
    return ShortArray(size) { i ->
        val edge = minOf(1.0, (size - 1 - i).toDouble() / fade)
        (sound[i] / loudest * edge * 0.8 * Short.MAX_VALUE).toInt().toShort()
    }
}

internal fun referenceTone(
    frequency: Double,
    type: GuitarType = GuitarType.Acoustic,
    sampleBank: GuitarSampleBank? = null,
): ShortArray {
    val size = TONE_RATE * TONE_MILLIS / 1000
    val fade = TONE_RATE / 50
    val sound = DoubleArray(size)
    addGuitarPluck(sound, 0, frequency, type, sampleBank, fadeInSamples = 200.0)
    val loudest = sound.maxOf { abs(it) }.coerceAtLeast(1e-9)
    return ShortArray(size) { i ->
        // Starting or stopping at full loudness would click.
        val edge = minOf(1.0, (size - 1 - i).toDouble() / fade)
        (sound[i] / loudest * edge * 0.65 * Short.MAX_VALUE).toInt().toShort()
    }
}

/** Uses a recorded guitar sample when available, otherwise falls back to Karplus–Strong synthesis. */
private fun addGuitarPluck(
    target: DoubleArray,
    start: Int,
    frequency: Double,
    type: GuitarType,
    sampleBank: GuitarSampleBank?,
    fadeInSamples: Double,
) {
    if (sampleBank?.addPluck(target, start, frequency, type, fadeInSamples) == true) return
    addKarplusStrongPluck(target, start, frequency, type, fadeInSamples)
}

/**
 * Extended Karplus–Strong plucked-string model with phase-compensated allpass fractional delay,
 * pick-position comb filtering, frequency-balanced decay, and a subtle acoustic body or electric
 * pickup resonance.
 */
private fun addKarplusStrongPluck(
    target: DoubleArray,
    start: Int,
    frequency: Double,
    type: GuitarType,
    fadeInSamples: Double,
) {
    if (frequency <= 0.0 || !frequency.isFinite() || start >= target.size) return
    val period = TONE_RATE / frequency
    if (period < 2.0) return

    val isAcoustic = type == GuitarType.Acoustic
    val damping = if (isAcoustic) 0.44 else 0.24
    val decayBase = if (isAcoustic) 0.9972 else 0.9986
    val pickPos = if (isAcoustic) 0.19 else 0.13
    val excitationLp = if (isAcoustic) 0.55 else 0.30
    val t60 = if (isAcoustic) 2.2 else 3.4
    val bodyFreq = if (isAcoustic) 185.0 else 850.0
    val bodyBandwidth = if (isAcoustic) 90.0 else 380.0
    val bodyMix = if (isAcoustic) 0.18 else 0.10

    val omega = 2.0 * PI * frequency / TONE_RATE
    val lpRe = (1.0 - damping) + damping * cos(omega)
    val lpIm = -damping * sin(omega)
    val lpMag = hypot(lpRe, lpIm).coerceAtLeast(1e-6)
    val lpDelay = -atan2(lpIm, lpRe) / omega

    val targetPerPeriod = 10.0.pow(-3.0 / (t60 * frequency))
    val balancedGain = (targetPerPeriod / lpMag).coerceIn(0.985, 0.9994)
    val gain = minOf(0.9995, 0.5 * balancedGain + 0.5 * decayBase)

    // Split the remaining loop delay into an integer buffer and a 1st-order allpass tuned at omega.
    val remaining = period - lpDelay
    val delayLength = floor(remaining - 0.5).toInt().coerceAtLeast(2)
    val delta = remaining - delayLength
    val num = sin((1.0 - delta) * omega * 0.5)
    val den = sin((1.0 + delta) * omega * 0.5)
    val allpassCoeff = if (abs(den) > 1e-12) num / den else (1.0 - delta) / (1.0 + delta)

    // Deterministic excitation keeps tones repeatable across renders and unit tests.
    var rngState = (frequency * 1000.0).roundToLong() xor
        if (isAcoustic) 0x5A3C9E17L else 0x1F9E2B4DL
    fun nextUniform(): Double {
        rngState = rngState * 6364136223846793005L + 1442695040888963407L
        val bits = (rngState ushr 11) and ((1L shl 53) - 1)
        return bits.toDouble() / (1L shl 53).toDouble() * 2.0 - 1.0
    }

    val excitation = DoubleArray(delayLength)
    var prevNoise = 0.0
    var sum = 0.0
    for (i in 0 until delayLength) {
        prevNoise = (1.0 - excitationLp) * nextUniform() + excitationLp * prevNoise
        val phase = 2.0 * PI * i / period
        val core = 0.35 * sin(phase) + 0.18 * sin(2.0 * phase)
        val value = 0.65 * prevNoise + core
        excitation[i] = value
        sum += value
    }
    val mean = sum / delayLength
    for (i in 0 until delayLength) excitation[i] -= mean

    val pickDelay = (pickPos * delayLength).roundToInt().coerceIn(1, delayLength - 1)
    val delayLine = DoubleArray(delayLength)
    var sumSq = 0.0
    for (i in 0 until delayLength) {
        val offset = if (i >= pickDelay) i - pickDelay else i - pickDelay + delayLength
        val value = excitation[i] - 0.55 * excitation[offset]
        delayLine[i] = value
        sumSq += value * value
    }
    val rms = sqrt(sumSq / delayLength)
    if (rms > 1e-9) {
        val invRms = 1.0 / rms
        for (i in 0 until delayLength) delayLine[i] *= invRms
    }

    val radius = exp(-PI * bodyBandwidth / TONE_RATE)
    val a1 = -2.0 * radius * cos(2.0 * PI * bodyFreq / TONE_RATE)
    val a2 = radius * radius
    val b0 = 1.0 - radius
    var by1 = 0.0
    var by2 = 0.0
    var bx1 = 0.0

    var index = 0
    var lpPrev = delayLine[delayLength - 1]
    var apX1 = 0.0
    var apY1 = 0.0
    for (i in start until target.size) {
        val x = delayLine[index]
        val lp = gain * ((1.0 - damping) * x + damping * lpPrev)
        lpPrev = x
        val apY = allpassCoeff * lp + apX1 - allpassCoeff * apY1
        apX1 = lp
        apY1 = apY
        delayLine[index] = apY
        index++
        if (index == delayLength) index = 0

        val body = b0 * (x - bx1) - a1 * by1 - a2 * by2
        bx1 = x
        by2 = by1
        by1 = body
        val sample = x + bodyMix * body

        // Starting at full loudness would click.
        val attack = if (fadeInSamples > 0.0) minOf(1.0, (i - start) / fadeInSamples) else 1.0
        target[i] += attack * sample
    }
}
