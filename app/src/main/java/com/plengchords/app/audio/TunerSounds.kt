package com.plengchords.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TONE_RATE = 44_100
private const val TONE_MILLIS = 1200
private const val CHIME_MILLIS = 600
private const val CHIME_STEP_SECONDS = 0.09
private val CHIME_NOTES = listOf(1318.5, 1975.5)

// Sound leaves the speaker, and reaches the microphone, a little after it was written.
private const val TAIL_MILLIS = 300

/** Plays a plucked note of [frequency] Hz and returns once it can no longer be heard. */
suspend fun playReferenceTone(frequency: Double) = play { referenceTone(frequency) }

/** Plays a short bell and returns once it can no longer be heard. */
suspend fun playChime() = play(::chime)

private suspend fun play(sound: () -> ShortArray) = withContext(Dispatchers.Default) {
    val samples = sound()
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
internal fun chime(): ShortArray = ShortArray(TONE_RATE * CHIME_MILLIS / 1000) { i ->
    val sound = CHIME_NOTES.withIndex().sumOf { (index, frequency) ->
        val t = i.toDouble() / TONE_RATE - index * CHIME_STEP_SECONDS
        // Rises within a few milliseconds, since a sudden start would click.
        if (t < 0) 0.0 else (1 - exp(-t * 800)) * exp(-t * 14) * sin(2 * PI * frequency * t)
    }
    (sound * 0.35 * Short.MAX_VALUE).toInt().toShort()
}

/** The overtones make low strings audible on a phone speaker, which cannot play their own pitch. */
internal fun referenceTone(frequency: Double): ShortArray {
    val size = TONE_RATE * TONE_MILLIS / 1000
    val fade = TONE_RATE / 50
    return ShortArray(size) { i ->
        val t = i.toDouble() / TONE_RATE
        val sound = (1..8).sumOf { k -> exp(-t * (1.5 + k)) * sin(2 * PI * k * frequency * t) / k }
        // Starting or stopping at full loudness would click.
        val edge = minOf(1.0, i / 200.0, (size - 1 - i).toDouble() / fade)
        (sound * edge * 0.45 * Short.MAX_VALUE).toInt().toShort()
    }
}
