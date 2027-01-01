package com.ksaetone.app.tuner

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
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
    private val compareWindow = window - 1

    /** The number of samples that [detect] needs. */
    val frameSize = window + longestPeriod + 1 + SMOOTHING - 1

    private val smooth = FloatArray(frameSize - SMOOTHING + 1)
    private val prefixEnergy = DoubleArray(smooth.size + 1)
    private val difference = DoubleArray(longestPeriod + 2)
    private val normalized = DoubleArray(longestPeriod + 2)

    private val fftSize = run {
        val needed = compareWindow + longestPeriod + 1
        var n = 1
        while (n < needed) n = n shl 1
        n
    }
    private val re = DoubleArray(fftSize)
    private val im = DoubleArray(fftSize)
    private val bitRev = IntArray(fftSize).also { table ->
        val bits = Integer.numberOfTrailingZeros(fftSize)
        for (i in 1 until fftSize) {
            table[i] = (table[i ushr 1] ushr 1) or ((i and 1) shl (bits - 1))
        }
    }
    private val cosTable = DoubleArray(fftSize ushr 1) { k -> cos(-2.0 * PI * k / fftSize) }
    private val sinTable = DoubleArray(fftSize ushr 1) { k -> sin(-2.0 * PI * k / fftSize) }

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
        var sum = 0.0
        var sumSq = 0.0
        for (sample in frame) {
            val v = sample.toDouble()
            sum += v
            sumSq += v * v
        }
        val mean = sum / frame.size
        return sqrt((sumSq / frame.size - mean * mean).coerceAtLeast(0.0))
    }

    /** Takes out high overtones, which make the match too sharp to place between samples. */
    private fun smooth(frame: FloatArray) {
        var sum = 0.0
        for (k in 0 until SMOOTHING) sum += frame[k]
        smooth[0] = (sum / SMOOTHING).toFloat()
        for (i in 1 until smooth.size) {
            sum += frame[i + SMOOTHING - 1].toDouble() - frame[i - 1].toDouble()
            smooth[i] = (sum / SMOOTHING).toFloat()
        }
    }

    /** Computes the YIN difference function via FFT cross-correlation and prefix-sum energies. */
    private fun compare() {
        prefixEnergy[0] = 0.0
        for (i in smooth.indices) {
            val s = smooth[i].toDouble()
            prefixEnergy[i + 1] = prefixEnergy[i] + s * s
        }

        re.fill(0.0)
        im.fill(0.0)
        for (i in 0 until compareWindow) re[i] = smooth[i].toDouble()
        val signalLength = compareWindow + longestPeriod + 1
        for (i in 0 until signalLength) im[i] = smooth[i].toDouble()

        fft(re, im)

        // Unpack A = FFT(a) and B = FFT(b) from Z = FFT(a + i*b) and store conj(conj(A) * B)
        // = A * conj(B) so a second forward FFT produces N * Re(IFFT(conj(A) * B)).
        val halfN = fftSize ushr 1
        re[0] = re[0] * im[0]
        im[0] = 0.0
        re[halfN] = re[halfN] * im[halfN]
        im[halfN] = 0.0
        for (k in 1 until halfN) {
            val nk = fftSize - k
            val zr = re[k]
            val zi = im[k]
            val mr = re[nk]
            val mi = im[nk]
            val ar = 0.5 * (zr + mr)
            val ai = 0.5 * (zi - mi)
            val br = 0.5 * (zi + mi)
            val bi = 0.5 * (mr - zr)
            val pr = ar * br + ai * bi
            val pi = ar * bi - ai * br
            re[k] = pr
            im[k] = -pi
            re[nk] = pr
            im[nk] = pi
        }

        fft(re, im)

        val invN = 1.0 / fftSize
        val energy0 = prefixEnergy[compareWindow]
        var total = 0.0
        normalized[0] = 1.0
        for (lag in 1..longestPeriod + 1) {
            val energyLag = prefixEnergy[lag + compareWindow] - prefixEnergy[lag]
            val sum = (energy0 + energyLag - 2.0 * re[lag] * invN).coerceAtLeast(0.0)
            difference[lag] = sum
            total += sum
            normalized[lag] = if (total == 0.0) 1.0 else sum * lag / total
        }
    }

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        for (i in 0 until fftSize) {
            val j = bitRev[i]
            if (i < j) {
                val tr = real[i]
                val ti = imag[i]
                real[i] = real[j]
                imag[i] = imag[j]
                real[j] = tr
                imag[j] = ti
            }
        }
        var size = 2
        while (size <= fftSize) {
            val half = size ushr 1
            val step = fftSize / size
            var start = 0
            while (start < fftSize) {
                var tableIndex = 0
                for (i in 0 until half) {
                    val wr = cosTable[tableIndex]
                    val wi = sinTable[tableIndex]
                    val even = start + i
                    val odd = even + half
                    val tr = wr * real[odd] - wi * imag[odd]
                    val ti = wr * imag[odd] + wi * real[odd]
                    real[odd] = real[even] - tr
                    imag[odd] = imag[even] - ti
                    real[even] += tr
                    imag[even] += ti
                    tableIndex += step
                }
                start += size
            }
            size = size shl 1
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
