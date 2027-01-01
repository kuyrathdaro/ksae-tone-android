package com.plengchords.app.tuner

import kotlin.math.sqrt

/**
 * Finds the pitch of a single plucked string with the YIN method.
 *
 * It looks for the time after which the sound repeats itself, rather than for the strongest
 * frequency. Phone microphones pick up little of a low string's own frequency, and its
 * overtones are often louder.
 */
class PitchDetector(private val sampleRate: Int) {
    private val longestPeriod = sampleRate / MIN_FREQUENCY
    private val window = sampleRate * WINDOW_MILLIS / 1000

    /** The number of samples that [detect] needs. */
    val frameSize = window + longestPeriod + 1 + SMOOTHING - 1

    private val smooth = FloatArray(frameSize - SMOOTHING + 1)
    private val difference = DoubleArray(longestPeriod + 2)
    private val normalized = DoubleArray(longestPeriod + 2)

    /** Returns the pitch in Hz, or null when [frame] is too quiet or has no clear pitch. */
    fun detect(frame: FloatArray): Double? {
        require(frame.size == frameSize) { "Expected $frameSize samples, got ${frame.size}" }
        if (loudness(frame) < MIN_LOUDNESS) return null
        smooth(frame)
        compare()

        var clearest = Double.MAX_VALUE
        for (lag in 2..longestPeriod) clearest = minOf(clearest, normalized[lag])
        if (clearest > MAX_NOISE) return null

        // The sound also repeats after two or three periods, so take the first good match. A
        // match clearly worse than the best one is an overtone.
        var lag = 2
        while (normalized[lag] > clearest + TOLERANCE) lag++
        while (lag < longestPeriod && normalized[lag + 1] < normalized[lag]) lag++
        if (lag == longestPeriod) return null

        val frequency = sampleRate / (lag + offsetOfMinimum(lag))
        return frequency.takeIf { it <= MAX_FREQUENCY }
    }

    private fun loudness(frame: FloatArray): Double {
        val mean = frame.average()
        return sqrt(frame.sumOf { (it - mean) * (it - mean) } / frame.size)
    }

    /** Takes out high overtones, which make the match too sharp to place between samples. */
    private fun smooth(frame: FloatArray) {
        for (i in smooth.indices) {
            var sum = 0f
            for (k in 0 until SMOOTHING) sum += frame[i + k]
            smooth[i] = sum / SMOOTHING
        }
    }

    private fun compare() {
        var total = 0.0
        normalized[0] = 1.0
        for (lag in 1..longestPeriod + 1) {
            var sum = 0f
            for (i in 0 until window - 1) {
                val change = smooth[i] - smooth[i + lag]
                sum += change * change
            }
            difference[lag] = sum.toDouble()
            total += sum
            normalized[lag] = if (total == 0.0) 1.0 else sum * lag / total
        }
    }

    /** Where the lowest point of the curve lies between samples, relative to [lag]. */
    private fun offsetOfMinimum(lag: Int): Double {
        val before = difference[lag - 1]
        val after = difference[lag + 1]
        val bend = before - 2 * difference[lag] + after
        return if (bend <= 0) 0.0 else ((before - after) / (2 * bend)).coerceIn(-1.0, 1.0)
    }

    private companion object {
        // Five semitones beyond the lowest and highest string, for a guitar far out of tune.
        const val MIN_FREQUENCY = 60
        const val MAX_FREQUENCY = 450.0
        const val WINDOW_MILLIS = 75
        const val SMOOTHING = 8
        const val MIN_LOUDNESS = 0.001
        const val MAX_NOISE = 0.2
        const val TOLERANCE = 0.05
    }
}
