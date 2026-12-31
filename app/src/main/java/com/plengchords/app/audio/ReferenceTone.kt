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

// Sound leaves the speaker, and reaches the microphone, a little after it was written.
private const val TAIL_MILLIS = 300

/** Plays a plucked note of [frequency] Hz and returns once it can no longer be heard. */
suspend fun playReferenceTone(frequency: Double) = withContext(Dispatchers.Default) {
    val samples = referenceTone(frequency)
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
        // Tuning works without the tone.
        Log.w("ReferenceTone", "Could not play the tone", e)
        return@withContext
    }
    try {
        val written = track.write(samples, 0, samples.size)
        if (written != samples.size || track.state != AudioTrack.STATE_INITIALIZED) {
            Log.w("ReferenceTone", "Could not load the tone: $written")
            return@withContext
        }
        track.play()
        delay((TONE_MILLIS + TAIL_MILLIS).toLong())
    } finally {
        track.release()
    }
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
