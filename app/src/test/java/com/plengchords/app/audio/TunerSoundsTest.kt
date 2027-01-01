package com.plengchords.app.audio

import com.plengchords.app.tuner.GuitarString
import com.plengchords.app.tuner.PitchDetector
import com.plengchords.app.tuner.centsBetween
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerSoundsTest {
    @Test
    fun hasThePitchOfTheString() {
        val detector = PitchDetector(MICROPHONE_SAMPLE_RATE)
        for (string in GuitarString.entries) {
            val tone = referenceTone(string.frequency())
            val frame = FloatArray(detector.frameSize) { tone[it + 1000] / 32768f }
            assertEquals(0.0, centsBetween(string.frequency(), detector.detect(frame)!!), 1.0)
        }
    }

    @Test
    fun startsAndEndsQuietlyWithoutClipping() {
        for (string in GuitarString.entries) {
            val tone = referenceTone(string.frequency())
            assertEquals(0, tone.first().toInt())
            assertEquals(0, tone.last().toInt())
            assertTrue(tone.maxOf { abs(it.toInt()) } < 32_000)
        }
        val chime = chime()
        assertEquals(0, chime.first().toInt())
        assertEquals(0.0, chime.last().toDouble(), 30.0)
        assertTrue(chime.maxOf { abs(it.toInt()) } < 32_000)
    }
}
