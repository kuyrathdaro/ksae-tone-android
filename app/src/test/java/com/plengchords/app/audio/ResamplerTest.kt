package com.plengchords.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResamplerTest {
    private fun sine(hz: Double, rate: Int, seconds: Double = 1.0) =
        FloatArray((rate * seconds).toInt()) { sin(2 * PI * hz * it / rate).toFloat() }

    private fun convert(input: FloatArray, from: Int, chunk: Int = input.size): FloatArray {
        val resampler = Resampler(from, OUT)
        val parts = input.toList().chunked(chunk).map { resampler.process(it.toFloatArray()) }
        return (parts + resampler.finish()).fold(FloatArray(0)) { all, part -> all + part }
    }

    @Test
    fun `keeps notes at the right pitch, level and time`() {
        for (rate in listOf(8_000, 22_050, 32_000, 44_100, 48_000)) {
            val output = convert(sine(440.0, rate), rate)
            val expected = sine(440.0, OUT)
            assertEquals("length from $rate", OUT, output.size)
            // The ends differ, because the song starts and stops there.
            for (i in 200 until OUT - 200) assertEquals("$rate Hz, $i", expected[i], output[i], 0.002f)
        }
    }

    @Test
    fun `removes sounds the output rate cannot hold`() {
        // Without a filter, 15 kHz would turn into a loud false tone at 7,050 Hz.
        val output = convert(sine(15_000.0, 44_100), 44_100)
        assertTrue(output.drop(200).dropLast(200).all { abs(it) < 0.001f })
    }

    @Test
    fun `gives the same result however the input is split`() {
        val input = sine(440.0, 48_000, 0.2)
        val whole = convert(input, 48_000)
        for (chunk in listOf(1, 37, 1152)) {
            assertTrue(whole.contentEquals(convert(input, 48_000, chunk)))
        }
    }

    private companion object {
        const val OUT = 22_050
    }
}
