package com.ksaetone.app.chords

import com.ksaetone.app.tuner.STANDARD_A4
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds which notes sound in a strummed chord, without a trained model.
 *
 * It knows roughly what the spectrum of every note on a guitar looks like, overtones included, and
 * looks for the mix of notes that explains the sound best. Looking only for strong frequencies
 * would not do, because the overtones of a C already contain a G and an E.
 */
class NoteDetector(private val sampleRate: Int, a4: Int = STANDARD_A4) {
    private val window = FloatArray(FRAME_SIZE) {
        (0.5 - 0.5 * cos(2 * PI * it / FRAME_SIZE)).toFloat()
    }
    private val fft = Fft(FRAME_SIZE)
    private val bands = makeBands(a4)
    private val templates = Array(HIGHEST_NOTE - LOWEST_NOTE + 1) { template(LOWEST_NOTE + it, a4) }

    /** How much every two notes look alike. */
    private val likeness = Array(templates.size) { i ->
        DoubleArray(templates.size) { k -> dot(templates[i], templates[k]) }
    }

    /**
     * Returns how strong each note sounds in [frame], counted in semitones above C. The strongest
     * is 1. Returns null when there is no clear note, as in noise.
     */
    fun detect(frame: FloatArray): DoubleArray? {
        require(frame.size == FRAME_SIZE) { "Expected $FRAME_SIZE samples, got ${frame.size}" }
        val mean = frame.average().toFloat()
        val spectrum = fft.magnitudes(FloatArray(FRAME_SIZE) { (frame[it] - mean) * window[it] })
        val peaks = withoutNoise(spectrum)
        val loudness = spectrum.sumOf { it * it }
        if (loudness == 0.0 || peaks.sumOf { it * it } < MIN_CLEAR * loudness) return null

        val heard = inBands(peaks)
        val length = sqrt(dot(heard, heard))
        if (length == 0.0) return null
        for (i in heard.indices) heard[i] /= length

        val strengths = DoubleArray(12)
        explain(heard).forEachIndexed { i, strength ->
            val note = (LOWEST_NOTE + i) % 12
            strengths[note] = max(strengths[note], strength)
        }
        val strongest = strengths.max()
        if (strongest == 0.0) return null
        return DoubleArray(12) { strengths[it] / strongest }
    }

    /** Keeps what stands out from its surroundings, which the knock of a strum does not. */
    private fun withoutNoise(spectrum: DoubleArray): DoubleArray {
        val around = DoubleArray(NOISE_BINS)
        return DoubleArray(spectrum.size) { bin ->
            for (i in around.indices) {
                around[i] = spectrum[(bin + i - NOISE_BINS / 2).coerceIn(spectrum.indices)]
            }
            around.sort()
            max(0.0, spectrum[bin] - NOISE_FACTOR * around[NOISE_BINS / 2])
        }
    }

    /**
     * The mix of notes, none of them negative, that comes closest to [heard]. Improves one note
     * at a time until they settle.
     */
    private fun explain(heard: DoubleArray): DoubleArray {
        val wanted = DoubleArray(templates.size) { dot(templates[it], heard) }
        val mix = DoubleArray(templates.size)
        repeat(ROUNDS) {
            for (i in mix.indices) {
                mix[i] = max(0.0, mix[i] + wanted[i] - dot(likeness[i], mix))
            }
        }
        return mix
    }

    /** A third of a semitone of the spectrum: [weights] for the bins from [first] on. */
    private class Band(val first: Int, val weights: DoubleArray)

    private fun makeBands(a4: Int): List<Band> {
        val binWidth = sampleRate.toDouble() / FRAME_SIZE
        fun note(frequency: Double) = 12 * log2(frequency / a4)
        val count = ((note(MAX_FREQUENCY) - note(MIN_FREQUENCY)) * BANDS_PER_NOTE).toInt()
        return List(count) { index ->
            val middle = note(MIN_FREQUENCY) + index.toDouble() / BANDS_PER_NOTE
            val frequency = a4 * 2.0.pow(middle / 12)
            // Low bands are narrower than a bin, and would miss what lies between two bins.
            val reach = max(1.0 / BANDS_PER_NOTE, 12 * log2(1 + binWidth / frequency))
            val bins = (frequency * 2.0.pow(-reach / 12) / binWidth).toInt()..
                (frequency * 2.0.pow(reach / 12) / binWidth).toInt() + 1
            val weights = bins.map { max(0.0, 1 - abs(note(it * binWidth) - middle) / reach) }
            Band(bins.first, weights.map { it / weights.sum() }.toDoubleArray())
        }
    }

    /** Evens out loud and quiet parts, so that a softly played string still counts. */
    private fun inBands(spectrum: DoubleArray) = DoubleArray(bands.size) { index ->
        val band = bands[index]
        var sum = 0.0
        for (i in band.weights.indices) sum += band.weights[i] * spectrum[band.first + i]
        sum.pow(EVENNESS)
    }

    /** What [midiNote] looks like in the bands, scaled to length 1. */
    private fun template(midiNote: Int, a4: Int): DoubleArray {
        val spectrum = DoubleArray(FRAME_SIZE / 2 + 1)
        val base = a4 * 2.0.pow((midiNote - 69) / 12.0)
        for (k in 1..OVERTONES) {
            // Stiff strings have overtones that are a little too high.
            val bin = k * base * sqrt(1 + STIFFNESS * k * k) * FRAME_SIZE / sampleRate
            for (i in (bin - LOBE).toInt() + 1..(bin + LOBE).toInt()) {
                if (i < spectrum.size) spectrum[i] += OVERTONE_DECAY.pow(k - 1) * lobe(i - bin)
            }
        }
        val bands = inBands(spectrum)
        val length = sqrt(dot(bands, bands))
        return DoubleArray(bands.size) { bands[it] / length }
    }

    /** The height of a pure tone in the spectrum, [x] bins away from its frequency. */
    private fun lobe(x: Double): Double = when {
        abs(x) < 1e-6 -> 1.0
        abs(abs(x) - 1) < 1e-6 -> 0.5
        else -> abs(sin(PI * x) / (PI * x) / (1 - x * x))
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    companion object {
        /** The number of samples that [detect] needs: 0.37 seconds from a phone's microphone. */
        const val FRAME_SIZE = 16_384

        // From the low E string, a semitone down, to the twelfth fret of the high one.
        private const val LOWEST_NOTE = 39
        private const val HIGHEST_NOTE = 76

        private const val MIN_FREQUENCY = 75.0
        private const val MAX_FREQUENCY = 4000.0
        private const val BANDS_PER_NOTE = 3

        // These were chosen with recorded strums from the GuitarSet dataset.
        private const val OVERTONES = 14
        private const val OVERTONE_DECAY = 0.6
        private const val STIFFNESS = 5e-5
        private const val EVENNESS = 0.35
        private const val NOISE_BINS = 15
        private const val NOISE_FACTOR = 2.0

        private const val LOBE = 4.0
        private const val ROUNDS = 60

        /** The part of the sound that must stand out from noise. */
        private const val MIN_CLEAR = 0.2
    }
}

/** The fast Fourier transform for [size] samples, which must be a power of two. */
internal class Fft(private val size: Int) {
    private val bits = size.countTrailingZeroBits()
    private val cosines = DoubleArray(size / 2) { cos(2 * PI * it / size) }
    private val sines = DoubleArray(size / 2) { sin(2 * PI * it / size) }

    init {
        require(size.countOneBits() == 1) { "$size is not a power of two" }
    }

    /** The strength of each frequency, from 0 to half the sample rate. */
    fun magnitudes(samples: FloatArray): DoubleArray {
        val real = DoubleArray(size) { samples[Integer.reverse(it) ushr (32 - bits)].toDouble() }
        val imaginary = DoubleArray(size)
        var half = 1
        while (half < size) {
            val step = size / (2 * half)
            for (start in 0 until size step 2 * half) {
                for (i in 0 until half) {
                    val a = start + i
                    val b = a + half
                    val c = cosines[i * step]
                    val s = sines[i * step]
                    val re = real[b] * c + imaginary[b] * s
                    val im = imaginary[b] * c - real[b] * s
                    real[b] = real[a] - re
                    imaginary[b] = imaginary[a] - im
                    real[a] += re
                    imaginary[a] += im
                }
            }
            half *= 2
        }
        return DoubleArray(size / 2 + 1) { hypot(real[it], imaginary[it]) }
    }
}
