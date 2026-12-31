package com.plengchords.app.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Every Android phone can record at this rate. */
const val MICROPHONE_SAMPLE_RATE = 44_100

/**
 * Listens to the microphone while collected. Emits the latest [frameSize] samples each time
 * [hop] new ones arrive, always in the same array.
 *
 * Reading blocks, so collect it on a background dispatcher. Throws [IOException] when the
 * microphone cannot be used.
 */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
fun microphoneFrames(frameSize: Int, hop: Int): Flow<FloatArray> = flow {
    require(hop in 1..frameSize)
    val recorder = openRecorder(hop)
    try {
        recorder.startRecording()
        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw IOException("The microphone did not start")
        }
        val input = ShortArray(hop)
        val frame = FloatArray(frameSize)
        var filled = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = recorder.read(input, 0, hop)
            if (count <= 0) throw IOException("The microphone stopped: $count")
            frame.copyInto(frame, 0, count, frameSize)
            for (i in 0 until count) frame[frameSize - count + i] = input[i] / 32768f
            filled = minOf(filled + count, frameSize)
            if (filled == frameSize) emit(frame)
        }
    } finally {
        recorder.release()
    }
}

@RequiresPermission(Manifest.permission.RECORD_AUDIO)
private fun openRecorder(hop: Int): AudioRecord {
    val channel = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val minBytes = AudioRecord.getMinBufferSize(MICROPHONE_SAMPLE_RATE, channel, encoding)
    if (minBytes <= 0) throw IOException("The microphone is not available: $minBytes")
    // Phones clean up the sound of the normal source for calls, which cuts off ringing strings.
    // They should leave the voice recognition source alone.
    val recorder = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        MICROPHONE_SAMPLE_RATE,
        channel,
        encoding,
        maxOf(minBytes, hop * Short.SIZE_BYTES * 4),
    )
    if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        recorder.release()
        throw IOException("The microphone could not be opened")
    }
    return recorder
}
