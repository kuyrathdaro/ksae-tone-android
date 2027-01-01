package com.ksaetone.app.tuner

import kotlin.math.abs

/** The [frequency] that was heard and the [target] that [string] should have, both in Hz. */
data class TunerReading(val string: GuitarString, val frequency: Double, val target: Double) {
    /** How far the string is from its note. Negative is flat, positive is sharp. */
    val cents: Double get() = centsBetween(target, frequency)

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

    /** The pitch, in Hz, of the A above middle C that all strings are measured from. */
    var a4: Int = STANDARD_A4
        set(value) {
            field = value
            tuned = emptySet()
            reset()
        }

    /** The notes that the strings should have. */
    var tuning: Tuning = Tuning.Standard
        set(value) {
            field = value
            tuned = emptySet()
            reset()
        }

    /** The strings that have been in tune for a moment and not heard out of tune since. */
    var tuned: Set<GuitarString> = emptySet()

    private val recent = ArrayDeque<Double>()
    private var missed = 0
    private var reading: TunerReading? = null
    private var previous: TunerReading? = null
    private var steady = 0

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
            val string = lockedString ?: tuning.nearestTo(pitch, a4)
            reading = TunerReading(string, pitch, tuning.frequency(string, a4)).also(::updateTuned)
        }
        return reading
    }

    fun reset() {
        recent.clear()
        missed = 0
        reading = null
        previous = null
        steady = 0
    }

    private fun updateTuned(reading: TunerReading) {
        val isSame = reading.string == previous?.string && reading.isInTune == previous?.isInTune
        steady = if (isSame) steady + 1 else 1
        previous = reading
        if (steady < MIN_STEADY) return
        if (reading.isInTune) {
            tuned += reading.string
        } else if (abs(reading.cents) < OTHER_NOTE_CENTS) {
            tuned -= reading.string
        }
    }

    private fun median(): Double = recent.sorted()[recent.size / 2]

    private companion object {
        const val MEDIAN_OF = 5
        const val MIN_AGREEING = 3
        const val NEW_NOTE_CENTS = 60.0

        // Half a second. A string starts a little sharp, and passes its note while being turned.
        const val MIN_STEADY = 10

        // Further off, the sound is more likely a fretted note or another string.
        const val OTHER_NOTE_CENTS = 50.0

        // About a second.
        const val MAX_MISSED = 20
    }
}
