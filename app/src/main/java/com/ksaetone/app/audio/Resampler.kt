package com.ksaetone.app.audio

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Streaming sample-rate converter for mono audio.
 *
 * A windowed-sinc low-pass filter removes everything the output rate cannot hold. Dropping
 * samples without it would fold high notes down onto wrong pitches.
 */
class Resampler(inputRate: Int, outputRate: Int) {
    private val up: Int
    private val down: Int
    private val half: Int
    private val filters: Array<FloatArray>

    // The input that later output still needs. pending[0] is input sample number pendingStart.
    private var pending: FloatArray
    private var pendingSize: Int
    private var pendingStart: Long
    private var inputCount = 0L
    private var outputCount = 0L

    init {
        require(inputRate > 0 && outputRate > 0) { "Sample rates must be positive" }
        val divisor = gcd(inputRate, outputRate)
        up = outputRate / divisor
        down = inputRate / divisor
        if (up == 1 && down == 1) {
            half = 0
            filters = emptyArray()
            pending = FloatArray(0)
            pendingSize = 0
            pendingStart = 0L
        } else {
            // As a fraction of the input rate, just below the lower of the two Nyquist limits.
            val cutoff = 0.5 * min(1.0, outputRate.toDouble() / inputRate) * 0.94
            half = ceil(ZERO_CROSSINGS / (2 * cutoff)).toInt()
            filters = Array(up) { phase -> filter(phase.toDouble() / up, cutoff) }
            // Silence before the first sample, so that the first output is centred on it.
            pending = FloatArray(half + 8192)
            pendingSize = half
            pendingStart = -half.toLong()
        }
    }

    /** Adds [count] samples and returns the output that is ready. */
    fun process(input: FloatArray, count: Int = input.size): FloatArray {
        inputCount += count
        if (up == 1 && down == 1) return input.copyOf(count)
        return convert(input, count, Long.MAX_VALUE)
    }

    /** Returns the rest of the output. Call once, after the last [process]. */
    fun finish(): FloatArray {
        if (up == 1 && down == 1) return FloatArray(0)
        return convert(FloatArray(half + 1), half + 1, (inputCount * up + down - 1) / down)
    }

    private fun convert(input: FloatArray, count: Int, outputLimit: Long): FloatArray {
        if (pendingSize + count > pending.size) {
            pending = pending.copyOf(maxOf(pendingSize + count, pending.size * 2))
        }
        input.copyInto(pending, pendingSize, 0, count)
        pendingSize += count

        // Output n sits at input position n * down / up and needs `half` samples on each side.
        val lastCentre = pendingStart + pendingSize - 1 - half
        val ready = if (lastCentre < 0) 0 else ((lastCentre + 1) * up - 1) / down + 1
        val output = FloatArray((min(ready, outputLimit) - outputCount).coerceAtLeast(0).toInt())
        for (i in output.indices) {
            val position = outputCount++ * down
            val weights = filters[(position % up).toInt()]
            val first = (position / up - half - pendingStart).toInt()
            var sum = 0f
            for (k in weights.indices) sum += weights[k] * pending[first + k]
            output[i] = sum
        }

        val keepFrom = (outputCount * down / up - half - pendingStart)
            .coerceIn(0, pendingSize.toLong()).toInt()
        pending.copyInto(pending, 0, keepFrom, pendingSize)
        pendingSize -= keepFrom
        pendingStart += keepFrom
        return output
    }

    private fun filter(fraction: Double, cutoff: Double): FloatArray {
        val weights = DoubleArray(2 * half + 1) { k ->
            val x = k - half - fraction
            val window = x / (half + 1)
            val blackman = 0.42 + 0.5 * cos(PI * window) + 0.08 * cos(2 * PI * window)
            val angle = 2 * PI * cutoff * x
            (if (angle == 0.0) 1.0 else sin(angle) / angle) * blackman
        }
        val sum = weights.sum()
        return FloatArray(weights.size) { (weights[it] / sum).toFloat() }
    }

    private companion object {
        const val ZERO_CROSSINGS = 16

        tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}
