package com.ksaetone.app.audio

import com.ksaetone.app.tuner.GuitarType
import com.ksaetone.app.tuner.PitchDetector
import com.ksaetone.app.tuner.centsBetween
import com.ksaetone.app.tuner.noteFrequency
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuitarSampleBankTest {
    @Test
    fun parsesSupportedSampleFileNames() {
        assertEquals(
            SampleDescriptor(GuitarType.Acoustic, 40, "wav"),
            parseSampleFileName("acoustic_E2.wav"),
        )
        assertEquals(
            SampleDescriptor(GuitarType.Acoustic, 40, "ogg"),
            parseSampleFileName("acoustic_40.ogg"),
        )
        assertEquals(
            SampleDescriptor(GuitarType.Electric, 54, "m4a"),
            parseSampleFileName("electric-Fs3.m4a"),
        )
        assertEquals(
            SampleDescriptor(GuitarType.Electric, 58, "mp3"),
            parseSampleFileName("ELECTRIC_Bb3.MP3"),
        )
        assertEquals(
            SampleDescriptor(GuitarType.Acoustic, 61, "flac"),
            parseSampleFileName("acoustic_C#4.flac"),
        )
        assertEquals(
            SampleDescriptor(null, 45, "wav"),
            parseSampleFileName("A2.wav"),
        )
        assertNull(parseSampleFileName("acoustic_E2.txt"))
        assertNull(parseSampleFileName("acoustic_12.wav"))
        assertNull(parseSampleFileName("acoustic_100.wav"))
        assertNull(parseSampleFileName("random_name.wav"))
        assertNull(parseSampleFileName(".wav"))
    }

    @Test
    fun decodesPcm16Pcm24Float32StereoExtraChunksAndResamples() {
        val tone16 = sineSamples(440.0, TONE_RATE, TONE_RATE / 2, amplitude = 0.5)
        val wav16 = buildWav(tone16, TONE_RATE, channels = 1, format = 1, bits = 16, withJunk = true)
        val decoded16 = decodeWav(wav16, TONE_RATE)!!
        assertEquals(1f, decoded16.maxOf { abs(it) }, 0.001f)
        assertTrue(decoded16.size > TONE_RATE / 3)

        val wavStereo = buildWav(tone16, TONE_RATE, channels = 2, format = 1, bits = 16)
        assertNotNull(decodeWav(wavStereo, TONE_RATE))

        val wav24 = buildWav(tone16, TONE_RATE, channels = 1, format = 1, bits = 24)
        assertEquals(1f, decodeWav(wav24, TONE_RATE)!!.maxOf { abs(it) }, 0.001f)

        val wavFloat = buildWav(tone16, TONE_RATE, channels = 1, format = 3, bits = 32)
        assertEquals(1f, decodeWav(wavFloat, TONE_RATE)!!.maxOf { abs(it) }, 0.001f)

        // Leading silence is trimmed down to a tiny lead-in.
        val padded = FloatArray(10_000 + tone16.size)
        tone16.copyInto(padded, 10_000)
        val decodedPadded = decodeWav(
            buildWav(padded, TONE_RATE, channels = 1, format = 1, bits = 16),
            TONE_RATE,
        )!!
        assertTrue(decodedPadded.size < padded.size - 8_000)

        // Resamples from 22,050 Hz up to 44,100 Hz.
        val halfRate = sineSamples(220.0, 22_050, 22_050 / 2, amplitude = 0.5)
        val resampled = decodeWav(
            buildWav(halfRate, 22_050, channels = 1, format = 1, bits = 16),
            TONE_RATE,
        )!!
        assertEquals(TONE_RATE / 2, resampled.size, 200)

        assertNull(decodeWav(byteArrayOf(1, 2, 3), TONE_RATE))
        assertNull(decodeWav(buildWav(FloatArray(1000), TONE_RATE, 1, 1, 16), TONE_RATE))
    }

    @Test
    fun pitchShiftsNearestSampleAccuratelyAndFallsBackOutOfRange() {
        val a2Samples = sineSamples(110.0, TONE_RATE, TONE_RATE * 2, amplitude = 0.8)
        val bank = GuitarSampleBank(
            acoustic = listOf(GuitarSample(midiNote = 45, samples = a2Samples)),
            electric = emptyList(),
        )
        assertTrue(bank.hasSamples(GuitarType.Acoustic))
        assertFalse(bank.hasSamples(GuitarType.Electric))
        assertNull(bank.findNearest(noteFrequency(45 + 13, 440), GuitarType.Acoustic))

        val detector = PitchDetector(MICROPHONE_SAMPLE_RATE)
        for (midi in listOf(43, 45, 47)) { // G2 (-2 st), A2 (0 st), B2 (+2 st)
            val target = noteFrequency(midi, 440)
            val tone = referenceTone(target, GuitarType.Acoustic, bank)
            assertEquals(0, tone.first().toInt())
            assertEquals(0, tone.last().toInt())
            val frame = FloatArray(detector.frameSize) { tone[it + 1000] / 32768f }
            val heard = detector.detect(frame)!!
            assertEquals("midi $midi", 0.0, centsBetween(target, heard), 1.0)
        }

        // Electric has no samples in this bank, so it cleanly falls back to synthesis.
        val synth = referenceTone(110.0, GuitarType.Electric)
        val hybrid = referenceTone(110.0, GuitarType.Electric, bank)
        assertTrue(synth.contentEquals(hybrid))

        // Hybrid acoustic uses the sample instead of synthesis.
        val acousticSynth = referenceTone(110.0, GuitarType.Acoustic)
        val acousticHybrid = referenceTone(110.0, GuitarType.Acoustic, bank)
        assertFalse(acousticSynth.contentEquals(acousticHybrid))
    }

    private fun sineSamples(
        frequency: Double,
        sampleRate: Int,
        count: Int,
        amplitude: Double,
    ): FloatArray = FloatArray(count) { i ->
        (sin(2.0 * PI * frequency * i / sampleRate) * amplitude).toFloat()
    }

    private fun buildWav(
        mono: FloatArray,
        sampleRate: Int,
        channels: Int,
        format: Int,
        bits: Int,
        withJunk: Boolean = false,
    ): ByteArray {
        val bytesPerSample = bits / 8
        val dataSize = mono.size * channels * bytesPerSample
        val out = ByteArrayOutputStream()
        fun writeAscii(text: String) = out.write(text.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) = out.write(
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
        )
        fun writeShortLE(v: Int) = out.write(
            ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()
        )

        val junkSize = if (withJunk) 5 else 0 // odd size checks 2-byte word alignment
        val riffPayload = 4 + (if (withJunk) 8 + junkSize + (junkSize and 1) else 0) + 24 + 8 + dataSize
        writeAscii("RIFF")
        writeIntLE(riffPayload)
        writeAscii("WAVE")
        if (withJunk) {
            writeAscii("JUNK")
            writeIntLE(junkSize)
            out.write(ByteArray(junkSize))
            if ((junkSize and 1) != 0) out.write(0)
        }
        writeAscii("fmt ")
        writeIntLE(16)
        writeShortLE(format)
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * channels * bytesPerSample)
        writeShortLE(channels * bytesPerSample)
        writeShortLE(bits)
        writeAscii("data")
        writeIntLE(dataSize)
        val scratch = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in mono) {
            repeat(channels) {
                when {
                    format == 1 && bits == 16 -> {
                        val s = (sample * 32767f).toInt().coerceIn(-32768, 32767)
                        writeShortLE(s)
                    }

                    format == 1 && bits == 24 -> {
                        val s = (sample * 8_388_607f).toInt().coerceIn(-8_388_608, 8_388_607)
                        out.write(s and 0xFF)
                        out.write((s shr 8) and 0xFF)
                        out.write((s shr 16) and 0xFF)
                    }

                    else -> {
                        scratch.clear()
                        scratch.putFloat(sample)
                        out.write(scratch.array())
                    }
                }
            }
        }
        return out.toByteArray()
    }
}
