package com.ksaetone.app.chords

import com.ksaetone.app.tuner.Tuning

/** The open strings that the shapes are made for, as MIDI notes, thickest first. */
val STANDARD_STRINGS = Tuning.Standard.notes

/** A string that is not played. */
const val MUTED = -1

/**
 * Where the fingers go, for the strings from thickest to thinnest.
 *
 * [frets] has 0 for an open string and [MUTED] for one that is not played. [fingers] counts from
 * 1 for the index finger to 4 for the little finger, and is 0 where no finger presses. A finger
 * on several strings lies flat across them.
 */
data class ChordShape(val frets: List<Int>, val fingers: List<Int>) {
    init {
        require(frets.size == STRING_COUNT && fingers.size == STRING_COUNT)
        require(frets.zip(fingers).all { (fret, finger) -> (fret > 0) == (finger > 0) })
    }

    /** The lowest fret that a diagram of this shape shows. */
    val firstFret: Int get() = if (frets.max() <= SHOWN_FRETS) 1 else position

    /** Whether any string sounds without a finger on it. */
    val hasOpenStrings: Boolean get() = 0 in frets

    /** The lowest fret that a finger presses. */
    val position: Int get() = frets.filter { it > 0 }.min()

    /** The sounding notes as MIDI notes, or null for muted strings. */
    fun notes(strings: List<Int> = STANDARD_STRINGS): List<Int?> =
        frets.zip(strings) { fret, open -> if (fret == MUTED) null else open + fret }

    companion object {
        const val STRING_COUNT = 6

        /** How many frets a diagram shows. No shape needs more. */
        const val SHOWN_FRETS = 4
    }
}

/** Ways to play this chord in standard tuning, the easiest first. There is always at least one. */
fun GuitarChord.shapes(): List<ChordShape> {
    val open = OPEN_SHAPES[name].orEmpty()
    val movable = MOVABLE_SHAPES.filter { it.kind == kind }
        .mapNotNull { it.at(this) }
        .sortedBy { it.position }
    return (open + movable).distinctBy { it.frets }.take(MAX_SHAPES)
}

private const val MAX_SHAPES = 3

/** Higher up, the frets of an acoustic guitar are hard to reach. */
private const val HIGHEST_START = 10

/** A shape that can slide along the neck. Its root is on [rootString], at [frets] + 0. */
private class MovableShape(
    val kind: ChordKind,
    val rootString: Int,
    val frets: List<Int>,
    val fingers: List<Int>,
) {
    /** This shape where it makes [chord], or null when that is an open chord or out of reach. */
    fun at(chord: GuitarChord): ChordShape? {
        val start = Math.floorMod(chord.root - STANDARD_STRINGS[rootString], 12)
        if (start !in 1..HIGHEST_START) return null
        return ChordShape(frets.map { if (it == MUTED) MUTED else it + start }, fingers)
    }
}

/** Reads a row such as `x 3 2 0 1 0`, where x is a muted string. */
private fun row(text: String): List<Int> =
    text.split(" ").map { if (it == "x") MUTED else it.toInt() }

/** Reads the fingers of [frets]. Strings without a finger are written as a dash. */
private fun fingerRow(text: String): List<Int> =
    text.split(" ").map { if (it == "-") 0 else it.toInt() }

private fun shape(frets: String, fingers: String) = ChordShape(row(frets), fingerRow(fingers))

private fun movable(kind: ChordKind, rootString: Int, frets: String, fingers: String) =
    MovableShape(kind, rootString, row(frets), fingerRow(fingers))

/** Shapes that slide, with the root on the low E (0), A (1) or D (2) string. */
private val MOVABLE_SHAPES = listOf(
    movable(ChordKind.Major, 0, "0 2 2 1 0 0", "1 3 4 2 1 1"),
    movable(ChordKind.Major, 1, "x 0 2 2 2 0", "- 1 2 3 4 1"),
    movable(ChordKind.Minor, 0, "0 2 2 0 0 0", "1 3 4 1 1 1"),
    movable(ChordKind.Minor, 1, "x 0 2 2 1 0", "- 1 3 4 2 1"),
    movable(ChordKind.Seventh, 0, "0 2 0 1 0 0", "1 3 1 2 1 1"),
    movable(ChordKind.Seventh, 1, "x 0 2 0 2 0", "- 1 3 1 4 1"),
    movable(ChordKind.MinorSeventh, 0, "0 2 0 0 0 0", "1 3 1 1 1 1"),
    movable(ChordKind.MinorSeventh, 1, "x 0 2 0 1 0", "- 1 3 1 2 1"),
    movable(ChordKind.MajorSeventh, 0, "0 x 1 1 0 x", "1 - 3 4 2 -"),
    movable(ChordKind.MajorSeventh, 1, "x 0 2 1 2 0", "- 1 3 2 4 1"),
    movable(ChordKind.Sus2, 1, "x 0 2 2 0 0", "- 1 3 4 1 1"),
    movable(ChordKind.Sus2, 2, "x x 0 2 3 0", "- - 1 3 4 1"),
    movable(ChordKind.Sus4, 0, "0 2 2 2 0 0", "1 2 3 4 1 1"),
    movable(ChordKind.Sus4, 1, "x 0 2 2 3 0", "- 1 2 3 4 1"),
)

/** Shapes that use open strings, or are easier than the sliding ones, by chord name. */
private val OPEN_SHAPES: Map<String, List<ChordShape>> = mapOf(
    "C" to listOf(shape("x 3 2 0 1 0", "- 3 2 - 1 -")),
    "D" to listOf(shape("x x 0 2 3 2", "- - - 1 3 2")),
    "E" to listOf(shape("0 2 2 1 0 0", "- 2 3 1 - -")),
    "F" to listOf(shape("x x 3 2 1 1", "- - 3 2 1 1")),
    "G" to listOf(shape("3 2 0 0 0 3", "2 1 - - - 3")),
    "A" to listOf(shape("x 0 2 2 2 0", "- - 1 2 3 -")),
    "Dm" to listOf(shape("x x 0 2 3 1", "- - - 2 3 1")),
    "Em" to listOf(shape("0 2 2 0 0 0", "- 2 3 - - -")),
    "Fm" to listOf(shape("x x 3 1 1 1", "- - 3 1 1 1")),
    "Am" to listOf(shape("x 0 2 2 1 0", "- - 2 3 1 -")),
    "C7" to listOf(shape("x 3 2 3 1 0", "- 3 2 4 1 -")),
    "D7" to listOf(shape("x x 0 2 1 2", "- - - 2 1 3")),
    "E7" to listOf(shape("0 2 0 1 0 0", "- 2 - 1 - -")),
    "G7" to listOf(shape("3 2 0 0 0 1", "3 2 - - - 1")),
    "A7" to listOf(shape("x 0 2 0 2 0", "- - 2 - 3 -")),
    "B7" to listOf(shape("x 2 1 2 0 2", "- 2 1 3 - 4")),
    "Dm7" to listOf(shape("x x 0 2 1 1", "- - - 2 1 1")),
    "Em7" to listOf(shape("0 2 0 0 0 0", "- 2 - - - -")),
    "Am7" to listOf(shape("x 0 2 0 1 0", "- - 2 - 1 -")),
    "Bm7" to listOf(shape("x 2 0 2 0 2", "- 1 - 2 - 3")),
    "Cmaj7" to listOf(shape("x 3 2 0 0 0", "- 3 2 - - -")),
    "Dmaj7" to listOf(shape("x x 0 2 2 2", "- - - 1 2 3")),
    "Emaj7" to listOf(shape("0 2 1 1 0 0", "- 3 1 2 - -")),
    "Fmaj7" to listOf(shape("x x 3 2 1 0", "- - 3 2 1 -")),
    "Gmaj7" to listOf(shape("3 2 0 0 0 2", "3 1 - - - 2")),
    "Amaj7" to listOf(shape("x 0 2 1 2 0", "- - 2 1 3 -")),
    "Csus2" to listOf(shape("x 3 0 0 1 3", "- 3 - - 1 4")),
    "Dsus2" to listOf(shape("x x 0 2 3 0", "- - - 1 3 -")),
    "Esus2" to listOf(shape("0 2 4 4 0 0", "- 1 3 4 - -")),
    "Fsus2" to listOf(shape("x x 3 0 1 3", "- - 3 - 1 4")),
    "Gsus2" to listOf(shape("3 0 0 2 3 3", "2 - - 1 3 4")),
    "Asus2" to listOf(shape("x 0 2 2 0 0", "- - 1 2 - -")),
    "Csus4" to listOf(shape("x 3 3 0 1 1", "- 3 4 - 1 1")),
    "Dsus4" to listOf(shape("x x 0 2 3 3", "- - - 1 3 4")),
    "Esus4" to listOf(shape("0 2 2 2 0 0", "- 2 3 4 - -")),
    "Gsus4" to listOf(shape("3 3 0 0 1 3", "2 3 - - 1 4")),
    "Asus4" to listOf(shape("x 0 2 2 3 0", "- - 1 2 3 -")),
)
