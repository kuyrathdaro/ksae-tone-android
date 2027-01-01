package com.ksaetone.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TONE_RATE = 44_100
private const val TONE_MILLIS = 1200
private const val STRUM_MILLIS = 2200
private const val STRUM_STEP_MILLIS = 45
private const val CHIME_MILLIS = 600
private const val CHIME_STEP_SECONDS = 0.09
private const val SCALE_STEP_MILLIS = 240
private const val SCALE_TAIL_MILLIS = 750
private const val MAX_CACHED_TONES = 12
private val CHIME_NOTES = doubleArrayOf(1318.5, 1975.5)

// Sound leaves the speaker, and reaches the microphone, a little after it was written.
private const val TAIL_MILLIS = 300

private val cachedChime: ShortArray by lazy(::chime)
private val toneCacheLock = Any()
private val cachedReferenceTones =
    object : LinkedHashMap<Double, ShortArray>(MAX_CACHED_TONES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Double, ShortArray>?) =
            size > MAX_CACHED_TONES
    }

private fun cachedReferenceTone(frequency: Double): ShortArray = synchronized(toneCacheLock) {
    cachedReferenceTones.getOrPut(frequency) { referenceTone(frequency) }
}

/** Plays a plucked note of [frequency] Hz and returns once it can no longer be heard. */
suspend fun playReferenceTone(frequency: Double) = play { cachedReferenceTone(frequency) }

/** Plays a slow strum over strings of these [frequencies], and returns once it is over. */
suspend fun playStrum(frequencies: List<Double>) = play { strum(frequencies) }

/** Plays an ascending scale of [frequencies] Hz and returns once the last note fades. */
suspend fun playScale(frequencies: List<Double>) = play { scaleSequence(frequencies) }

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
internal fun strum(frequencies: List<Double>): ShortArray {
    val size = TONE_RATE * STRUM_MILLIS / 1000
    val sound = DoubleArray(size)
    frequencies.forEachIndexed { index, frequency ->
        val start = index * STRUM_STEP_MILLIS * TONE_RATE / 1000
        addPluck(sound, start, frequency, fadeInSamples = 200.0)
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
internal fun scaleSequence(frequencies: List<Double>): ShortArray {
    if (frequencies.isEmpty()) return ShortArray(0)
    val totalMillis = (frequencies.size - 1) * SCALE_STEP_MILLIS + SCALE_TAIL_MILLIS
    val size = TONE_RATE * totalMillis / 1000
    val sound = DoubleArray(size)
    frequencies.forEachIndexed { index, frequency ->
        val start = index * SCALE_STEP_MILLIS * TONE_RATE / 1000
        addPluck(sound, start, frequency, fadeInSamples = 200.0)
    }
    val loudest = sound.maxOf { abs(it) }.coerceAtLeast(1e-9)
    val fade = TONE_RATE / 10
    return ShortArray(size) { i ->
        val edge = minOf(1.0, (size - 1 - i).toDouble() / fade)
        (sound[i] / loudest * edge * 0.8 * Short.MAX_VALUE).toInt().toShort()
    }
}

internal fun referenceTone(frequency: Double): ShortArray {
    val size = TONE_RATE * TONE_MILLIS / 1000
    val fade = TONE_RATE / 50
    val sound = DoubleArray(size)
    addPluck(sound, 0, frequency)
    return ShortArray(size) { i ->
        // Starting or stopping at full loudness would click.
        val edge = minOf(1.0, i / 200.0, (size - 1 - i).toDouble() / fade)
        (sound[i] * edge * 0.45 * Short.MAX_VALUE).toInt().toShort()
    }
}

/**
 * Adds a plucked string starting at sample [start] into [target]. The overtones make low strings
 * audible on a phone speaker, which cannot play their own pitch.
 */
private fun addPluck(
    target: DoubleArray,
    start: Int,
    frequency: Double,
    fadeInSamples: Double = 0.0,
) {
    val harmonics = 8
    val s = DoubleArray(harmonics)
    val c = DoubleArray(harmonics) { 1.0 }
    val cosStep = DoubleArray(harmonics) { idx ->
        cos(2.0 * PI * (idx + 1) * frequency / TONE_RATE)
    }
    val sinStep = DoubleArray(harmonics) { idx ->
        sin(2.0 * PI * (idx + 1) * frequency / TONE_RATE)
    }
    val decay = DoubleArray(harmonics) { idx -> 1.0 / (idx + 1) }
    val decayStep = DoubleArray(harmonics) { idx -> exp(-(1.5 + idx + 1) / TONE_RATE) }
    for (i in start until target.size) {
        var sample = 0.0
        for (idx in 0 until harmonics) {
            val sv = s[idx]
            val cv = c[idx]
            val dv = decay[idx]
            sample += dv * sv
            val cs = cosStep[idx]
            val ss = sinStep[idx]
            s[idx] = sv * cs + cv * ss
            c[idx] = cv * cs - sv * ss
            decay[idx] = dv * decayStep[idx]
        }
        // Starting at full loudness would click.
        val gain = if (fadeInSamples > 0.0) minOf(1.0, (i - start) / fadeInSamples) else 1.0
        target[i] += gain * sample
    }
}
