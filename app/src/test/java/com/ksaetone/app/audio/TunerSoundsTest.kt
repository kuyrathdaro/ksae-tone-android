package com.ksaetone.app.audio

import com.ksaetone.app.chords.ALL_CHORDS
import com.ksaetone.app.chords.NoteDetector
import com.ksaetone.app.chords.checkChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.GuitarString
import com.ksaetone.app.tuner.GuitarType
import com.ksaetone.app.tuner.PitchDetector
import com.ksaetone.app.tuner.Tuning
import com.ksaetone.app.tuner.centsBetween
import com.ksaetone.app.tuner.noteFrequency
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerSoundsTest {
    @Test
    fun hasThePitchOfTheString() {
        val detector = PitchDetector(MICROPHONE_SAMPLE_RATE)
        for (type in GuitarType.entries) {
            for (string in GuitarString.entries) {
                val target = Tuning.Standard.frequency(string)
                val tone = referenceTone(target, type)
                val frame = FloatArray(detector.frameSize) { tone[it + 1000] / 32768f }
                val heard = detector.detect(frame)!!
                assertEquals("$type $string", 0.0, centsBetween(target, heard), 1.0)
            }
        }
    }

    @Test
    fun startsAndEndsQuietlyWithoutClipping() {
        for (type in GuitarType.entries) {
            for (string in GuitarString.entries) {
                val tone = referenceTone(Tuning.Standard.frequency(string), type)
                assertEquals(0, tone.first().toInt())
                assertEquals(0, tone.last().toInt())
                assertTrue(tone.maxOf { abs(it.toInt()) } < 32_000)
            }
        }
        val chime = chime()
        assertEquals(0, chime.first().toInt())
        assertEquals(0.0, chime.last().toDouble(), 30.0)
        assertTrue(chime.maxOf { abs(it.toInt()) } < 32_000)
    }

    @Test
    fun acousticAndElectricProduceDistinctTones() {
        val frequency = Tuning.Standard.frequency(GuitarString.A)
        val acoustic = referenceTone(frequency, GuitarType.Acoustic)
        val electric = referenceTone(frequency, GuitarType.Electric)
        val averageDiff = acoustic.indices.sumOf { abs(acoustic[it] - electric[it]) }.toDouble() /
            acoustic.size
        assertTrue("Expected distinct acoustic and electric waveforms, diff=$averageDiff", averageDiff > 100.0)
    }

    @Test
    fun strumHasTheNotesOfItsChordWithoutClipping() {
        val detector = NoteDetector(MICROPHONE_SAMPLE_RATE)
        for (type in GuitarType.entries) {
            for (chord in ALL_CHORDS) {
                for (shape in chord.shapes()) {
                    val sound = strum(
                        shape.notes().filterNotNull().map { noteFrequency(it, 440) },
                        type,
                    )
                    assertEquals(0, sound.first().toInt())
                    assertEquals(0, sound.last().toInt())
                    assertTrue(sound.maxOf { abs(it.toInt()) } < 32_000)
                    val frame = FloatArray(NoteDetector.FRAME_SIZE) { sound[it + 12_000] / 32768f }
                    val heard = detector.detect(frame)!!
                    assertTrue("$type ${chord.name}", checkChord(chord, shape, heard).isRight)
                }
            }
        }
    }

    @Test
    fun scaleSequenceStartsAndEndsQuietlyWithoutClipping() {
        assertEquals(0, scaleSequence(emptyList()).size)
        val frequencies = listOf(45, 48, 50, 52, 55, 57).map { noteFrequency(it, 440) }
        val expectedMillis = (frequencies.size - 1) * 240 + 750
        for (type in GuitarType.entries) {
            val sound = scaleSequence(frequencies, type)
            assertEquals(0, sound.first().toInt())
            assertEquals(0, sound.last().toInt())
            assertTrue(sound.maxOf { abs(it.toInt()) } < 32_000)
            assertEquals(MICROPHONE_SAMPLE_RATE * expectedMillis / 1000, sound.size)
        }
    }
}
