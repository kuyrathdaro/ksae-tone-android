package com.ksaetone.app.tuner

import androidx.annotation.StringRes
import com.ksaetone.app.R
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** The A above middle C, in Hz, that other notes are usually measured from. */
const val STANDARD_A4 = 440

/** The strings of a guitar, thickest first, named after their notes in standard tuning. */
enum class GuitarString(val number: Int) { LowE(6), A(5), D(4), G(3), B(2), HighE(1) }

private val LETTERS =
    listOf("C", "D\u266D", "D", "E\u266D", "E", "F", "G\u266D", "G", "A\u266D", "A", "B\u266D", "B")

/** Which note each string should have. [notes] are MIDI notes, thickest string first. */
enum class Tuning(@param:StringRes val label: Int, val notes: List<Int>) {
    Standard(R.string.tuner_standard, listOf(40, 45, 50, 55, 59, 64)),
    DropD(R.string.tuner_drop_d, listOf(38, 45, 50, 55, 59, 64)),
    HalfStepDown(R.string.tuner_half_step_down, listOf(39, 44, 49, 54, 58, 63)),
    OpenG(R.string.tuner_open_g, listOf(38, 43, 50, 55, 59, 62));

    private fun note(string: GuitarString) = notes[string.ordinal]

    fun letter(string: GuitarString): String = LETTERS[note(string) % 12]

    /** Tells strings with the same letter apart, such as E2 and E4. */
    fun octave(string: GuitarString): Int = note(string) / 12 - 1

    /** In Hz, when the A above middle C is at [a4] Hz. */
    fun frequency(string: GuitarString, a4: Int = STANDARD_A4): Double =
        noteFrequency(note(string), a4)

    fun nearestTo(frequency: Double, a4: Int = STANDARD_A4): GuitarString =
        GuitarString.entries.minBy { abs(centsBetween(frequency(it, a4), frequency)) }

    /**
     * How many semitones all strings are above standard tuning, or null when some are moved more
     * than others. Only then do chords need other finger shapes.
     */
    val shift: Int? get() =
        notes.zip(Standard.notes) { note, standard -> note - standard }.distinct().singleOrNull()
}

/** The frequency of [midiNote] in Hz, when the A above middle C is at [a4] Hz. */
fun noteFrequency(midiNote: Int, a4: Int): Double = a4 * 2.0.pow((midiNote - 69) / 12.0)

/** How far [to] is above [from], in hundredths of a semitone. */
fun centsBetween(from: Double, to: Double): Double = 1200 * log2(to / from)
