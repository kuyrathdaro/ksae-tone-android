package com.ksaetone.app.audio

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetronomeTest {
    @Test
    fun clicksStartAndEndQuietlyWithoutClippingAndAccentIsLouder() {
        val accent = accentClick()
        val beat = beatClick()
        assertEquals(0, accent.first().toInt())
        assertEquals(0, accent.last().toInt())
        assertEquals(0, beat.first().toInt())
        assertEquals(0, beat.last().toInt())
        val accentPeak = accent.maxOf { abs(it.toInt()) }
        val beatPeak = beat.maxOf { abs(it.toInt()) }
        assertTrue(accentPeak < 32_000)
        assertTrue(beatPeak < 32_000)
        assertTrue(accentPeak > beatPeak)
    }

    @Test
    fun tapTempoAveragesClampsAndResets() {
        val tap = TapTempo()
        assertNull(tap.tap(0L))
        assertEquals(120, tap.tap(500L))
        assertEquals(120, tap.tap(1000L))

        tap.reset()
        assertNull(tap.tap(0L))
        assertEquals(75, tap.tap(800L))

        // Pause longer than resetAfterMillis starts a fresh measurement.
        assertNull(tap.tap(4_000L))
        assertEquals(MAX_BPM, tap.tap(4_100L))

        // Non-increasing timestamp resets.
        assertNull(tap.tap(4_000L))
        assertEquals(MIN_BPM, tap.tap(6_000L))
    }

    @Test
    fun waveMaintainsAccurateBeatSpacingWithoutDrift() {
        val chunk = ShortArray(1024)
        val wave = MetronomeWave(accent = shortArrayOf(100), beat = shortArrayOf(50))
        val bpm = 117
        val expectedPeriod = samplesPerBeat(bpm)
        val beatPositions = mutableListOf<Int>()
        val beatNumbers = mutableListOf<Int>()
        val totalSamples = METRONOME_RATE * 10
        var offset = 0
        while (offset < totalSamples) {
            val started = wave.fill(chunk, bpm, beatsPerMeasure = 4)
            if (started >= 0) beatNumbers += started
            for (i in chunk.indices) {
                if (chunk[i].toInt() != 0) beatPositions += offset + i
            }
            offset += chunk.size
        }
        assertEquals(0, beatNumbers.first())
        assertTrue(beatPositions.size >= 19)
        beatPositions.forEachIndexed { index, sample ->
            assertEquals(index * expectedPeriod, sample.toDouble(), 1.0)
            assertEquals(index % 4, beatNumbers[index])
        }
    }

    @Test
    fun waveWrapsOnTimeSignatureChangeAndRespondsToSpeedUp() {
        val chunk = ShortArray(1024)
        val wave = MetronomeWave(accent = shortArrayOf(100), beat = shortArrayOf(50))
        val beats = mutableListOf<Int>()
        var offset = 0
        val targetBeatCount = 4
        // Run 4/4 until beat 3 (fourth beat) has started.
        while (beats.size < targetBeatCount) {
            val started = wave.fill(chunk, bpm = 120, beatsPerMeasure = 4)
            if (started >= 0) beats += started
            offset += chunk.size
        }
        assertEquals(listOf(0, 1, 2, 3), beats)
        // Switching to 3/4 should wrap the next beat cleanly back to 0.
        var nextBeat = -1
        while (nextBeat < 0) {
            nextBeat = wave.fill(chunk, bpm = 120, beatsPerMeasure = 3)
        }
        assertEquals(0, nextBeat)

        // Start a very slow beat at 40 BPM, then jump to 200 BPM and verify rapid response.
        val jumpWave = MetronomeWave(accent = shortArrayOf(100), beat = shortArrayOf(50))
        assertEquals(0, jumpWave.fill(chunk, bpm = 40, beatsPerMeasure = 4))
        var samplesWaited = chunk.size
        var jumpedBeat = -1
        while (jumpedBeat < 0 && samplesWaited < METRONOME_RATE) {
            jumpedBeat = jumpWave.fill(chunk, bpm = 200, beatsPerMeasure = 4)
            samplesWaited += chunk.size
        }
        assertEquals(1, jumpedBeat)
        assertTrue(samplesWaited <= samplesPerBeat(200) + chunk.size * 2)
    }
}
