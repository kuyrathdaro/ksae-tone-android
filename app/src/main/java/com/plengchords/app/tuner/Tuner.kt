package com.plengchords.app.tuner

import kotlin.math.abs

/** How far a string is from its note. Negative [cents] are flat, positive ones sharp. */
data class TunerReading(val string: GuitarString, val cents: Double) {
    val isInTune: Boolean get() = abs(cents) <= IN_TUNE_CENTS

    companion object {
        const val IN_TUNE_CENTS = 5.0
    }
}

/** Turns a stream of detected pitches into steady readings. */
class Tuner {
    /** The only string to compare with, or null to use the one nearest to the sound. */
    var lockedString: GuitarString? = null
        set(value) {
            field = value
            reset()
        }

    private val recent = ArrayDeque<Double>()
    private var missed = 0
    private var reading: TunerReading? = null

    /** Adds the next detected pitch in Hz, or null when none was heard. */
    fun add(frequency: Double?): TunerReading? {
        if (frequency == null) {
            // Keep showing a fading string for a moment.
            if (++missed > MAX_MISSED) reset()
            return reading
        }
        missed = 0
        if (recent.isNotEmpty() && abs(centsBetween(median(), frequency)) > NEW_NOTE_CENTS) {
            recent.clear()
        }
        recent.addLast(frequency)
        if (recent.size > MEDIAN_OF) recent.removeFirst()
        // One stray pitch, such as the pick hitting the string, does not move the needle.
        if (recent.size >= MIN_AGREEING) {
            val pitch = median()
            val string = lockedString ?: GuitarString.nearestTo(pitch)
            reading = TunerReading(string, centsBetween(string.frequency, pitch))
        }
        return reading
    }

    fun reset() {
        recent.clear()
        missed = 0
        reading = null
    }

    private fun median(): Double = recent.sorted()[recent.size / 2]

    private companion object {
        const val MEDIAN_OF = 5
        const val MIN_AGREEING = 3
        const val NEW_NOTE_CENTS = 60.0

        // About a second.
        const val MAX_MISSED = 20
    }
}
