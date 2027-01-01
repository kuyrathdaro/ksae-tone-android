package com.ksaetone.app.chords

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrumListenerTest {
    private val rate = 44_100

    private fun chord(root: String, kind: ChordKind) = GuitarChord(NOTE_NAMES.indexOf(root), kind)

    /** Half a second of a quiet room, then one second of a strum that takes 50 ms. */
    private fun strum(
        notes: List<Int?>,
        a4: Double = 440.0,
        loudness: Double = 0.05,
        noise: Double = 0.0002,
    ): FloatArray {
        val random = Random(3)
        val sound = FloatArray(rate * 3 / 2) { random.nextDouble(-noise, noise).toFloat() }
        notes.forEachIndexed { index, note ->
            if (note == null) return@forEachIndexed
            val frequency = a4 * 2.0.pow((note - 69) / 12.0)
            val start = rate / 2 + index * rate / 100
            for (k in 1..12) {
                val phase = random.nextDouble(2 * PI)
                for (i in start until sound.size) {
                    val t = (i - start).toDouble() / rate
                    val wave = sin(2 * PI * k * frequency * t + phase)
                    sound[i] += (loudness / k * exp(-t * (1 + k / 2.0)) * wave).toFloat()
                }
            }
        }
        return sound
    }

    /** What [listener] heard in every strum while [sound] came in. */
    private fun hear(listener: StrumListener, sound: FloatArray): List<DoubleArray> =
        (NoteDetector.FRAME_SIZE..sound.size step listener.hop).mapNotNull {
            listener.add(sound.copyOfRange(it - NoteDetector.FRAME_SIZE, it))
        }

    private fun check(target: GuitarChord, sound: FloatArray, a4: Int = 440): ChordCheck =
        checkChord(target, target.shapes().first(), hear(StrumListener(rate, a4), sound).single())

    @Test
    fun acceptsTheFirstShapeOfEveryChord() {
        for (chord in ALL_CHORDS) {
            val result = check(chord, strum(chord.shapes().first().notes()))
            assertTrue("${chord.name}: $result", result.isRight)
        }
    }

    @Test
    fun turnsDownChordsThatShareNotes() {
        val c = chord("C", ChordKind.Major)
        for (played in listOf(chord("C", ChordKind.Minor), chord("A", ChordKind.Minor),
            chord("E", ChordKind.Minor), chord("G", ChordKind.Major), chord("C", ChordKind.Sus4))) {
            val result = check(c, strum(played.shapes().first().notes()))
            assertTrue("${played.name} passed as C", !result.isRight)
        }
    }

    @Test
    fun tellsWhichNotesAreWrong() {
        // An A minor whose finger on the B string is missing, which leaves it open.
        val sus2 = check(chord("A", ChordKind.Minor), strum(listOf(null, 45, 52, 57, 59, 64)))
        assertEquals(setOf(0), sus2.missing)
        assertEquals(setOf(11), sus2.extra)
    }

    @Test
    fun hearsQuietAndNoisyStrums() {
        val g = chord("G", ChordKind.Major)
        val notes = g.shapes().first().notes()
        assertTrue(check(g, strum(notes, loudness = 0.008)).isRight)
        assertTrue(check(g, strum(notes, noise = 0.01)).isRight)
    }

    @Test
    fun followsTheReferencePitch() {
        val d = chord("D", ChordKind.Major)
        val low = strum(d.shapes().first().notes(), a4 = 430.0)
        assertTrue(check(d, low, a4 = 430).isRight)
    }

    @Test
    fun ignoresSilenceAndKnocks() {
        assertEquals(0, hear(StrumListener(rate), strum(emptyList())).size)
        val random = Random(4)
        val knock = strum(emptyList())
        for (i in 0 until rate / 2) {
            knock[rate / 2 + i] += (0.2 * exp(-i / 2000.0) * random.nextDouble(-1.0, 1.0)).toFloat()
        }
        assertEquals(0, hear(StrumListener(rate), knock).size)
        assertNull(NoteDetector(rate).detect(FloatArray(NoteDetector.FRAME_SIZE)))
    }

    @Test
    fun hearsOneStrumAfterAnother() {
        val em = chord("E", ChordKind.Minor)
        val right = strum(em.shapes().first().notes())
        val wrong = strum(chord("A", ChordKind.Minor).shapes().first().notes())
        val results = hear(StrumListener(rate), right + wrong + right)
            .map { checkChord(em, em.shapes().first(), it).isRight }
        assertEquals(listOf(true, false, true), results)
    }

    @Test
    fun asksOnlyForNotesOfTheShape() {
        val strengths = DoubleArray(12)
        for (note in listOf(0, 4, 10)) strengths[note] = 1.0
        val c7 = chord("C", ChordKind.Seventh)
        // The open C7 has no G, and the one at the third fret does.
        val (open, barre) = c7.shapes()
        assertTrue(checkChord(c7, open, strengths).isRight)
        assertEquals(setOf(7), checkChord(c7, barre, strengths).missing)
    }

    @Test
    fun fourierTransformFindsATone() {
        val samples = FloatArray(1024) { sin(2 * PI * 50 * it / 1024).toFloat() }
        val spectrum = Fft(1024).magnitudes(samples)
        assertEquals(50, spectrum.indices.maxBy { spectrum[it] })
        assertEquals(512.0, spectrum[50], 0.01)
        assertEquals(0.0, spectrum[49], 0.01)
    }
}
