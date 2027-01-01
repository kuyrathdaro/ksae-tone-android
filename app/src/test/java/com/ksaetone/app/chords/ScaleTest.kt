package com.ksaetone.app.chords

import com.ksaetone.app.tuner.Tuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleTest {
    @Test
    fun allScaleDefinitionsAreWellFormed() {
        for (kind in ScaleKind.entries) {
            assertEquals(kind.name, kind.intervals.size, kind.degreeLabels.size)
            assertEquals(kind.name, 0, kind.intervals.first())
            assertEquals(kind.name, "1", kind.degreeLabels.first())
            for (i in 0 until kind.intervals.lastIndex) {
                assertTrue(kind.name, kind.intervals[i] < kind.intervals[i + 1])
            }
            assertTrue(kind.name, kind.intervals.last() <= 11)
        }
    }

    @Test
    fun computesNotesAndDegreesForCommonScales() {
        val aMinorPent = GuitarScale(root = 9, ScaleKind.MinorPentatonic)
        assertEquals(listOf("A", "C", "D", "E", "G"), aMinorPent.notes.map(Spelling.Sharps::nameOf))
        assertEquals("1", aMinorPent.degreeOf(9))
        assertEquals("b3", aMinorPent.degreeOf(0))
        assertEquals("b7", aMinorPent.degreeOf(7))
        assertNull(aMinorPent.degreeOf(11))
        assertFalse(aMinorPent.contains(11))

        val cMajor = GuitarScale(root = 0, ScaleKind.Major)
        assertEquals(
            listOf("C", "D", "E", "F", "G", "A", "B"),
            cMajor.notes.map(Spelling.Sharps::nameOf),
        )

        val aBlues = GuitarScale(root = 9, ScaleKind.Blues)
        assertEquals("b5", aBlues.degreeOf(3))
        assertEquals(listOf("A", "C", "D", "Eb", "E", "G"), aBlues.notes.map(Spelling.Flats::nameOf))
    }

    @Test
    fun fretboardGridMatchesTuningsAndOctaves() {
        val aMinorPent = GuitarScale(root = 9, ScaleKind.MinorPentatonic)
        for (tuning in listOf(Tuning.Standard, Tuning.DropD, Tuning.OpenG)) {
            val grid = aMinorPent.fretboard(tuning)
            assertEquals(6, grid.size)
            for ((stringIndex, row) in grid.withIndex()) {
                assertEquals(EXPLORER_FRET_COUNT + 1, row.size)
                assertEquals(tuning.notes[stringIndex], row.first().midiNote)
                assertEquals(row.first().midiNote + 12, row.last().midiNote)
                assertEquals(row.first().pitchClass, row.last().pitchClass)
            }
        }
    }

    @Test
    fun ascendingMidiNotesStartsAtLowestRootAndEndsOneOctaveUp() {
        val aMinorPent = GuitarScale(root = 9, ScaleKind.MinorPentatonic)
        assertEquals(listOf(45, 48, 50, 52, 55, 57), aMinorPent.ascendingMidiNotes(Tuning.Standard))

        val eMinorPent = GuitarScale(root = 4, ScaleKind.MinorPentatonic)
        assertEquals(listOf(40, 43, 45, 47, 50, 52), eMinorPent.ascendingMidiNotes(Tuning.DropD))

        val gMajor = GuitarScale(root = 7, ScaleKind.Major)
        assertEquals(
            listOf(43, 45, 47, 48, 50, 52, 54, 55),
            gMajor.ascendingMidiNotes(Tuning.OpenG),
        )
    }

    @Test
    fun hitTestMapsRowsFretsAndBoundsCorrectly() {
        val neckLeft = 50f
        val neckTop = 10f
        val neckWidth = 600f
        val neckHeight = 180f
        val openWidth = 50f

        // Top row is high E (stringIndex 5); bottom row is low E (stringIndex 0).
        assertEquals(5 to 0, hitTestFretboard(20f, 15f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertEquals(0 to 0, hitTestFretboard(20f, 185f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertEquals(5 to 1, hitTestFretboard(55f, 15f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertEquals(0 to 12, hitTestFretboard(649f, 185f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertEquals(0 to 12, hitTestFretboard(650f, 185f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertEquals(3 to 5, hitTestFretboard(275f, 80f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))

        // Outside bounds returns null.
        assertNull(hitTestFretboard(-1f, 50f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertNull(hitTestFretboard(651f, 50f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertNull(hitTestFretboard(100f, 9f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
        assertNull(hitTestFretboard(100f, 190f, neckLeft, neckTop, neckWidth, neckHeight, openWidth))
    }
}
