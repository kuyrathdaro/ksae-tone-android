package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordShapesTest {
    private fun forEachShape(check: (GuitarChord, ChordShape) -> Unit) {
        for (chord in ALL_CHORDS) for (shape in chord.shapes()) check(chord, shape)
    }

    @Test
    fun everyChordHasAShape() {
        assertEquals(84, ALL_CHORDS.size)
        for (chord in ALL_CHORDS) assertTrue(chord.name, chord.shapes().isNotEmpty())
    }

    @Test
    fun shapesSoundOnlyTheNotesOfTheirChord() {
        forEachShape { chord, shape ->
            val heard = shape.notes().filterNotNull().map { it % 12 }.toSet()
            // The usual open C7 leaves out the fifth, which a seventh chord can do without.
            val expected = if (chord.name == "C7" && shape.firstFret == 1 && 0 in shape.frets) {
                chord.notes.toSet() - 7
            } else {
                chord.notes.toSet()
            }
            assertEquals("${chord.name} ${shape.frets}", expected, heard)
        }
    }

    @Test
    fun lowestNoteIsTheRoot() {
        forEachShape { chord, shape ->
            val lowest = shape.notes().filterNotNull().min()
            assertEquals("${chord.name} ${shape.frets}", chord.root, lowest % 12)
        }
    }

    @Test
    fun fingersCanReach() {
        forEachShape { chord, shape ->
            val name = "${chord.name} ${shape.frets}"
            val pressed = shape.frets.zip(shape.fingers).filter { it.first > 0 }
            val reach = pressed.maxOf { it.first } - pressed.minOf { it.first }
            assertTrue(name, reach < ChordShape.SHOWN_FRETS)
            assertTrue(name, shape.frets.max() < shape.firstFret + ChordShape.SHOWN_FRETS)
            for ((fret, finger) in pressed) {
                for ((otherFret, otherFinger) in pressed) {
                    // One finger presses one fret, and a higher finger never a lower fret.
                    if (finger == otherFinger) assertEquals(name, fret, otherFret)
                    if (finger < otherFinger) assertTrue(name, fret <= otherFret)
                }
            }
        }
    }

    @Test
    fun knowsTheUsualShapes() {
        fun frets(root: String, kind: ChordKind) =
            GuitarChord(NOTE_NAMES.indexOf(root), kind).shapes().map { it.frets.joinToString("") }
        assertEquals("-132010", frets("C", ChordKind.Major).first())
        assertEquals(listOf("-1-13211", "133211"), frets("F", ChordKind.Major).take(2))
        assertEquals("-124432", frets("B", ChordKind.Minor).first())
    }

    @Test
    fun labelsOfShapesDiffer() {
        for (chord in ALL_CHORDS) {
            val labels = chord.shapes().map { shape ->
                val strings = shape.frets.count { it != MUTED }
                if (shape.hasOpenStrings) 0 to 0 else shape.position to strings
            }
            assertEquals(chord.name, labels.size, labels.toSet().size)
        }
    }

    @Test
    fun namesChords() {
        val chord = GuitarChord(10, ChordKind.MinorSeventh)
        assertEquals("A#m7", chord.name)
        assertEquals("Bbm7", chord.otherName)
        assertEquals(null, GuitarChord(0, ChordKind.Major).otherName)
    }

    @Test
    fun findsChordsByName() {
        for (chord in ALL_CHORDS) {
            assertEquals(chord, findChord(chord.name))
            chord.otherName?.let { assertEquals(chord, findChord(it)) }
        }
        val names = mapOf(
            "am" to "Am", "A minor" to "Am", "c major" to "C", "f# min 7" to "F#m7",
            "Bb" to "A#", "b" to "B", "bb" to "A#", "bm" to "Bm", "CM7" to "Cmaj7", "FM" to "F",
            "G\u266Fm" to "G#m", "E flat major" to "D#", "dsus" to "Dsus4", " G7 " to "G7",
        )
        for ((typed, name) in names) assertEquals(typed, name, findChord(typed)?.name)
        for (typed in listOf("", "h", "C9", "hello")) assertEquals(typed, null, findChord(typed))
    }

    @Test
    fun levelsGrowFromOpenChordsToAllOfThem() {
        val names = ChordLevel.Beginner.chords.map { it.name }
        assertEquals(listOf("C", "D", "Dm", "E", "Em", "G", "A", "Am"), names)
        assertEquals(48, ChordLevel.Intermediate.chords.size)
        assertEquals(ALL_CHORDS, ChordLevel.Advanced.chords)
    }

    @Test
    fun levelsOfferWhatTheyHaveAndWhatIsShown() {
        val level = ChordLevel.Beginner
        val cMinor = GuitarChord(0, ChordKind.Minor)
        assertEquals(listOf(ChordKind.Major), level.kinds(GuitarChord(0, ChordKind.Major)))
        assertEquals(listOf(ChordKind.Major, ChordKind.Minor), level.kinds(cMinor))
        assertEquals(listOf(0, 2, 4, 7, 9), level.roots(cMinor))
        assertEquals(GuitarChord(0, ChordKind.Major), level.nearest(cMinor))
        // A search found A#sus2, which is not on this level.
        val found = GuitarChord(10, ChordKind.Sus2)
        assertEquals(listOf(0, 2, 4, 7, 9, 10), level.roots(found))
        assertEquals(listOf(ChordKind.Sus2), level.kinds(found))
        assertEquals(GuitarChord(0, ChordKind.Major), level.nearest(found))
    }

    @Test
    fun knowsWhenTypingOnCanHelp() {
        for (typed in listOf("", "C", "C ma", "Dsu", "F s")) assertTrue(typed, couldBeChord(typed))
        for (typed in listOf("H", "C9", "Am8")) assertFalse(typed, couldBeChord(typed))
    }
}
