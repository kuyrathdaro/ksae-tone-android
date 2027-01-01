package com.ksaetone.app.tuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** The A above middle C, in Hz, that other notes are usually measured from. */
const val STANDARD_A4 = 440

/** The strings of a guitar in standard tuning, thickest first. */
enum class GuitarString(val number: Int, val letter: String, private val midiNote: Int) {
    LowE(6, "E", 40),
    A(5, "A", 45),
    D(4, "D", 50),
    G(3, "G", 55),
    B(2, "B", 59),
    HighE(1, "E", 64);

    /** In Hz, when the A above middle C is at [a4] Hz. */
    fun frequency(a4: Int = STANDARD_A4): Double = noteFrequency(midiNote, a4)

    /** Tells strings with the same letter apart: the thickest is E2, the thinnest E4. */
    val octave: Int get() = midiNote / 12 - 1

    companion object {
        fun nearestTo(frequency: Double, a4: Int = STANDARD_A4): GuitarString =
            entries.minBy { abs(centsBetween(it.frequency(a4), frequency)) }
    }
}

/** The frequency of [midiNote] in Hz, when the A above middle C is at [a4] Hz. */
fun noteFrequency(midiNote: Int, a4: Int): Double = a4 * 2.0.pow((midiNote - 69) / 12.0)

/** How far [to] is above [from], in hundredths of a semitone. */
fun centsBetween(from: Double, to: Double): Double = 1200 * log2(to / from)
