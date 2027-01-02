package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChordTransposeTest {
    @Test
    fun transposeWrapsAcrossOctave() {
        val cMajor = GuitarChord(0, ChordKind.Major)
        assertEquals(GuitarChord(10, ChordKind.Major), cMajor.transpose(-2))
        assertEquals(GuitarChord(2, ChordKind.Major), GuitarChord(11, ChordKind.Major).transpose(3))
        assertEquals(cMajor, cMajor.transpose(12))
    }

    @Test
    fun chordForCapoHandlesNoChordAndUnknownLabels() {
        assertEquals(findChord("C"), chordForCapo("C", 0))
        assertEquals(findChord("Em"), chordForCapo("F#m", 2))
        assertEquals(findChord("G"), chordForCapo("G/B", 0))
        assertEquals(findChord("F"), chordForCapo("G/B", 2))
        assertEquals("F/A", transposeChordLabel("G/B", 2, Spelling.Sharps))
        assertNull(chordForCapo(NO_CHORD, 3))
        assertNull(chordForCapo("Cdim", 2))
        assertNull(chordForCapo("???", 1))
    }

    @Test
    fun transposeChordLabelFormatsSpellingAndFallbacks() {
        assertEquals(NO_CHORD, transposeChordLabel(NO_CHORD, 4, Spelling.Flats))
        assertEquals("C", transposeChordLabel("C", 0, Spelling.Sharps))
        assertEquals("A#", transposeChordLabel("C", 2, Spelling.Sharps))
        assertEquals("Bb", transposeChordLabel("C", 2, Spelling.Flats))
        assertEquals("Db", transposeChordLabel("C#", 0, Spelling.Flats))
        assertEquals("C/E", transposeChordLabel("C/E", 0, Spelling.Sharps))
        assertEquals("Bb/D", transposeChordLabel("C/E", 2, Spelling.Flats))
        assertEquals("A#/D", transposeChordLabel("C/E", 2, Spelling.Sharps))
        assertEquals("Cdim", transposeChordLabel("Cdim", 0, Spelling.Sharps))
        assertEquals("Bdim", transposeChordLabel("C#dim", 2, Spelling.Sharps))
        assertEquals("???", transposeChordLabel("???", 3, Spelling.Sharps))
    }

    @Test
    fun suggestCapoPrefersOpenShapesAndKeepsLowestTie() {
        val openSong = listOf("G", "D", "Em", "C").mapIndexed { i, c ->
            ChordSegment(i * 2.0, (i + 1) * 2.0, c)
        }
        assertEquals(0, suggestCapo(openSong))

        val fSharpSong = listOf("F#", "C#", "D#m", "B").mapIndexed { i, c ->
            ChordSegment(i * 2.0, (i + 1) * 2.0, c)
        }
        assertEquals(6, suggestCapo(fSharpSong))

        val ebSong = listOf("Eb", "Bb", "Cm", "Ab").mapIndexed { i, c ->
            ChordSegment(i * 2.0, (i + 1) * 2.0, c)
        }
        assertEquals(3, suggestCapo(ebSong))

        assertEquals(0, suggestCapo(emptyList()))
        assertEquals(0, suggestCapo(listOf(ChordSegment(0.0, 4.0, NO_CHORD))))
        assertEquals(0, suggestCapo(listOf(ChordSegment(0.0, 0.0, "F#"))))
    }

    @Test
    fun nextChordIndexSkipsNoChordAndRepeats() {
        val segments = listOf(
            ChordSegment(0.0, 1.0, NO_CHORD),
            ChordSegment(1.0, 2.0, "C"),
            ChordSegment(2.0, 3.0, "C"),
            ChordSegment(3.0, 4.0, NO_CHORD),
            ChordSegment(4.0, 5.0, "G"),
            ChordSegment(5.0, 6.0, NO_CHORD),
        )
        assertEquals(1, nextChordIndex(segments, -1))
        assertEquals(1, nextChordIndex(segments, 0))
        assertEquals(4, nextChordIndex(segments, 1))
        assertEquals(4, nextChordIndex(segments, 2))
        assertEquals(4, nextChordIndex(segments, 3))
        assertEquals(-1, nextChordIndex(segments, 4))
        assertEquals(-1, nextChordIndex(segments, 5))
        assertEquals(-1, nextChordIndex(emptyList(), 0))
    }
}
