package com.ksaetone.app.chords

import com.ksaetone.app.tuner.STANDARD_A4
import kotlin.math.max
import kotlin.math.sqrt

/**
 * What one strum sounded like next to the notes of [shape]. Notes are counted in semitones above C.
 *
 * It tells which notes sound, not on which string, so another shape of the same chord passes too.
 */
data class ChordCheck(val shape: ChordShape, val missing: Set<Int>, val extra: Set<Int>) {
    val isRight: Boolean get() = missing.isEmpty() && extra.isEmpty()
}

/**
 * Compares [shape], a way to play [chord], with the [strengths] of the twelve notes that were
 * heard. The strongest is 1.
 */
fun checkChord(chord: GuitarChord, shape: ChordShape, strengths: DoubleArray): ChordCheck {
    val fifth = (chord.root + 7) % 12
    // Some shapes leave out a note of their chord.
    val played = shape.notes().filterNotNull().map { it % 12 }.toSet()
    return ChordCheck(
        shape,
        missing = played.filterTo(mutableSetOf()) { note ->
            // The root's own overtones hide the fifth, and a chord keeps its character without it.
            strengths[note] < if (note == fifth) MIN_FIFTH else MIN_STRENGTH
        },
        extra = (0 until 12).filterTo(mutableSetOf()) {
            it !in chord.notes && strengths[it] > MAX_EXTRA
        },
    )
}

// Chosen with recorded strums from the GuitarSet dataset. Chords with other notes rarely pass, at
// the cost of sometimes turning down a right one.
private const val MIN_STRENGTH = 0.16
private const val MIN_FIFTH = 0.05
private const val MAX_EXTRA = 0.4

/** Waits for strums in the sound of the microphone, and tells which notes each one has. */
class StrumListener(sampleRate: Int, a4: Int = STANDARD_A4) {
    /** How many new samples each frame for [add] should bring. */
    val hop = sampleRate / HOPS_PER_SECOND

    private val detector = NoteDetector(sampleRate, a4)
    private val levels = ArrayDeque<Double>()
    private var loudest = 0.0

    /** Hops since the strum was at its loudest, or null while waiting for one. */
    private var age: Int? = null
    private val heard = mutableListOf<DoubleArray>()

    /**
     * Adds the latest [NoteDetector.FRAME_SIZE] samples, of which the last [hop] are new. About
     * three quarters of a second after a strum, returns once how strong each of the twelve notes
     * is, as [checkChord] needs it.
     */
    fun add(frame: FloatArray): DoubleArray? {
        val level = loudness(frame, frame.size - hop)
        val isStrum = level > MIN_LOUDNESS && levels.size == BEFORE && level > JUMP * levels.min()
        levels.addLast(level)
        if (levels.size > BEFORE) levels.removeFirst()

        val current = age
        when {
            // The strings of a slow strum start one after the other.
            isStrum && (current == null || level > loudest) -> {
                loudest = level
                age = 0
                heard.clear()
                return null
            }

            current == null -> return null
        }
        val newAge = current!! + 1
        age = newAge
        val isOver = level < FADED * loudest
        if (!isOver && newAge in LOOK_AT) detector.detect(frame)?.let { heard += it }
        if (!isOver && newAge < LOOK_AT.last()) return null

        age = null
        // A knock, or strings that were damped at once, say nothing about the chord.
        if (heard.isEmpty()) return null
        return DoubleArray(12) { note -> heard.sumOf { it[note] } / heard.size }
    }

    /** Clears buffered frames and any in-progress strum, e.g. while app audio is playing. */
    fun reset() {
        levels.clear()
        heard.clear()
        loudest = 0.0
        age = null
    }

    private fun loudness(frame: FloatArray, from: Int): Double {
        var sum = 0.0
        var squares = 0.0
        for (i in from until frame.size) {
            sum += frame[i]
            squares += frame[i] * frame[i]
        }
        val count = frame.size - from
        return sqrt(max(0.0, squares / count - (sum / count) * (sum / count)))
    }

    private companion object {
        const val HOPS_PER_SECOND = 20

        /** A strum is this much louder than the quietest of the [BEFORE] hops before it. */
        const val JUMP = 2.5
        const val BEFORE = 4
        const val MIN_LOUDNESS = 0.003

        /** Below this part of its loudest, the sound is no longer worth hearing. */
        const val FADED = 0.03

        /** The first look starts right after the strum, and the others make it more certain. */
        val LOOK_AT = listOf(9, 11, 13)
    }
}
