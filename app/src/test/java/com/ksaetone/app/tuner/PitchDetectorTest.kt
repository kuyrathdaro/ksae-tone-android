package com.ksaetone.app.tuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchDetectorTest {
    private val rate = 44_100
    private val detector = PitchDetector(rate)

    /** A decaying string whose overtone number k has the loudness overtone(k). */
    private fun pluck(
        frequency: Double,
        loudness: Double = 0.1,
        noise: Double = 0.0,
        overtone: (Int) -> Double = { 1.0 / it },
    ): FloatArray {
        val random = Random(1)
        return FloatArray(detector.frameSize) { i ->
            val t = i.toDouble() / rate
            val sound = (1..20).sumOf { k ->
                overtone(k) * exp(-t * (1 + k / 2.0)) * sin(2 * PI * k * frequency * t + k * k)
            }
            (loudness * (sound + noise * random.nextDouble(-1.0, 1.0))).toFloat()
        }
    }

    private fun assertPitch(expected: Double, frame: FloatArray, tolerance: Double = 1.0) {
        val heard = detector.detect(frame)
        assertNotNull("No pitch found for $expected Hz", heard)
        val error = centsBetween(expected, heard!!)
        assertTrue("$expected Hz was heard as $heard Hz", abs(error) <= tolerance)
    }

    @Test
    fun hearsEveryStringWithinOneCent() {
        val frequencies = Tuning.entries.flatMap { tuning ->
            GuitarString.entries.map { tuning.frequency(it) }
        }
        for (note in frequencies.distinct()) {
            for (cents in listOf(-250, -30, -5, 0, 5, 30, 250)) {
                val frequency = note * 2.0.pow(cents / 1200.0)
                assertPitch(frequency, pluck(frequency))
            }
        }
    }

    @Test
    fun hearsLowStringWhoseOwnFrequencyIsAlmostMissing() {
        val lowE = Tuning.Standard.frequency(GuitarString.LowE)
        assertPitch(lowE, pluck(lowE) { k -> if (k == 1) 0.02 else 1.0 / k })
        assertPitch(lowE, pluck(lowE) { k -> if (k == 2) 1.0 else 0.25 / k })
    }

    @Test
    fun hearsBrightAndNoisyStrings() {
        for (string in GuitarString.entries) {
            val frequency = Tuning.Standard.frequency(string)
            assertPitch(frequency, pluck(frequency) { 1 / sqrt(it.toDouble()) })
            assertPitch(frequency, pluck(frequency, noise = 0.3), tolerance = 3.0)
        }
    }

    @Test
    fun hearsQuietStringButNotSilence() {
        assertPitch(110.0, pluck(110.0, loudness = 0.003))
        assertNull(detector.detect(FloatArray(detector.frameSize)))
        assertNull(detector.detect(pluck(110.0, loudness = 0.0003)))
    }

    @Test
    fun ignoresNoiseAndPitchesNoStringCanHave() {
        val random = Random(2)
        repeat(20) {
            val noise = FloatArray(detector.frameSize) { random.nextDouble(-0.2, 0.2).toFloat() }
            assertNull(detector.detect(noise))
        }
        assertNull(detector.detect(pluck(1000.0)))
        assertNull(detector.detect(pluck(40.0)))
    }

    @Test
    fun ignoresConstantOffset() {
        val frame = pluck(196.0)
        val expected = detector.detect(frame)!!
        val shifted = FloatArray(frame.size) { frame[it] + 0.2f }
        assertEquals(expected, detector.detect(shifted)!!, 0.01)
    }

    @Test
    fun hearsStringsAtOtherSampleRates() {
        val frequencies = Tuning.entries.flatMap { tuning ->
            GuitarString.entries.map { tuning.frequency(it) }
        }.distinct()
        for (sampleRate in listOf(22_050, 48_000)) {
            val rateDetector = PitchDetector(sampleRate)
            for (frequency in frequencies) {
                val frame = FloatArray(rateDetector.frameSize) { i ->
                    val t = i.toDouble() / sampleRate
                    val sound = (1..12).sumOf { k ->
                        exp(-t * (1 + k / 2.0)) * sin(2 * PI * k * frequency * t + k * k) / k
                    }
                    (0.1 * sound).toFloat()
                }
                val heard = rateDetector.detect(frame)
                assertNotNull("No pitch found for $frequency Hz at $sampleRate Hz", heard)
                val error = centsBetween(frequency, heard!!)
                assertTrue("$frequency Hz at $sampleRate Hz was heard as $heard Hz", abs(error) <= 1.0)
            }
        }
    }
}
