package com.plengchords.app.tuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** The strings of a guitar in standard tuning, thickest first, with A4 at 440 Hz. */
enum class GuitarString(val number: Int, val letter: String, midiNote: Int) {
    LowE(6, "E", 40),
    A(5, "A", 45),
    D(4, "D", 50),
    G(3, "G", 55),
    B(2, "B", 59),
    HighE(1, "E", 64);

    /** In Hz. */
    val frequency: Double = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

    companion object {
        fun nearestTo(frequency: Double): GuitarString =
            entries.minBy { abs(centsBetween(it.frequency, frequency)) }
    }
}

/** How far [to] is above [from], in hundredths of a semitone. */
fun centsBetween(from: Double, to: Double): Double = 1200 * log2(to / from)
