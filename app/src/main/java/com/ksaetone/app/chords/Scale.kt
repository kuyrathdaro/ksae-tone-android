package com.ksaetone.app.chords

import androidx.annotation.StringRes
import com.ksaetone.app.R
import com.ksaetone.app.tuner.Tuning

/** Number of frets shown on the horizontal scale explorer fretboard (0 through 12). */
const val EXPLORER_FRET_COUNT = 12

/** Whether scale dots on the fretboard show note names or interval degrees. */
enum class FretLabelMode { Notes, Degrees }

/** Guitar scales with semitone [intervals] and matching interval [degreeLabels] from the root. */
enum class ScaleKind(
    @param:StringRes val label: Int,
    val intervals: List<Int>,
    val degreeLabels: List<String>,
) {
    MinorPentatonic(
        R.string.scale_minor_pentatonic,
        listOf(0, 3, 5, 7, 10),
        listOf("1", "b3", "4", "5", "b7"),
    ),
    MajorPentatonic(
        R.string.scale_major_pentatonic,
        listOf(0, 2, 4, 7, 9),
        listOf("1", "2", "3", "5", "6"),
    ),
    Blues(
        R.string.scale_blues,
        listOf(0, 3, 5, 6, 7, 10),
        listOf("1", "b3", "4", "b5", "5", "b7"),
    ),
    Major(
        R.string.scale_major,
        listOf(0, 2, 4, 5, 7, 9, 11),
        listOf("1", "2", "3", "4", "5", "6", "7"),
    ),
    NaturalMinor(
        R.string.scale_natural_minor,
        listOf(0, 2, 3, 5, 7, 8, 10),
        listOf("1", "2", "b3", "4", "5", "b6", "b7"),
    ),
    Dorian(
        R.string.scale_dorian,
        listOf(0, 2, 3, 5, 7, 9, 10),
        listOf("1", "2", "b3", "4", "5", "6", "b7"),
    ),
    Mixolydian(
        R.string.scale_mixolydian,
        listOf(0, 2, 4, 5, 7, 9, 10),
        listOf("1", "2", "3", "4", "5", "6", "b7"),
    ),
}

/** One playable string/fret position along with its scale membership and interval label. */
data class FretNote(
    val stringIndex: Int,
    val fret: Int,
    val midiNote: Int,
    val pitchClass: Int,
    val isRoot: Boolean,
    val degree: String?,
) {
    val inScale: Boolean get() = degree != null
    val octave: Int get() = midiNote / 12 - 1
}

/** A musical scale anchored at [root] (0 = C through 11 = B). */
data class GuitarScale(val root: Int, val kind: ScaleKind) {
    init {
        require(root in 0 until 12)
    }

    /** Pitch classes belonging to this scale, root first. */
    val notes: List<Int> get() = kind.intervals.map { (root + it) % 12 }

    fun degreeOf(pitchClass: Int): String? {
        val interval = Math.floorMod(pitchClass - root, 12)
        val index = kind.intervals.indexOf(interval)
        return if (index >= 0) kind.degreeLabels[index] else null
    }

    fun contains(pitchClass: Int): Boolean = degreeOf(pitchClass) != null

    /** Ascending MIDI notes for one octave plus the upper root, starting at the lowest root. */
    fun ascendingMidiNotes(tuning: Tuning = Tuning.Standard): List<Int> {
        val lowestOpen = tuning.notes.min()
        val start = lowestOpen + Math.floorMod(root - lowestOpen, 12)
        return kind.intervals.map { start + it } + (start + 12)
    }

    /** Six strings (thickest index 0 to thinnest index 5), each spanning frets `0..maxFret`. */
    fun fretboard(
        tuning: Tuning = Tuning.Standard,
        maxFret: Int = EXPLORER_FRET_COUNT,
    ): List<List<FretNote>> = tuning.notes.mapIndexed { stringIndex, openMidi ->
        List(maxFret + 1) { fret ->
            val midi = openMidi + fret
            val pitchClass = Math.floorMod(midi, 12)
            val degree = degreeOf(pitchClass)
            FretNote(
                stringIndex = stringIndex,
                fret = fret,
                midiNote = midi,
                pitchClass = pitchClass,
                isRoot = pitchClass == root,
                degree = degree,
            )
        }
    }
}

/**
 * Maps a tap coordinate on the horizontal fretboard to `(stringIndex, fret)` where row 0 at the
 * top is the thinnest string (`stringCount - 1`) and the bottom row is the thickest string (`0`).
 * Returns null when the tap falls outside the open-string column and fretted neck.
 */
internal fun hitTestFretboard(
    x: Float,
    y: Float,
    neckLeft: Float,
    neckTop: Float,
    neckWidth: Float,
    neckHeight: Float,
    openWidth: Float,
    maxFret: Int = EXPLORER_FRET_COUNT,
    stringCount: Int = ChordShape.STRING_COUNT,
): Pair<Int, Int>? {
    if (neckWidth <= 0f || neckHeight <= 0f || maxFret <= 0 || stringCount <= 0) return null
    if (y < neckTop || y >= neckTop + neckHeight) return null
    if (x < neckLeft - openWidth || x > neckLeft + neckWidth) return null
    val row = ((y - neckTop) / neckHeight * stringCount).toInt().coerceIn(0, stringCount - 1)
    val stringIndex = stringCount - 1 - row
    val fret = if (x < neckLeft) {
        0
    } else {
        (((x - neckLeft) / neckWidth) * maxFret).toInt().coerceIn(0, maxFret - 1) + 1
    }
    return stringIndex to fret
}
