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

        // Tapping at MIN_BPM (2000 ms apart) should still register without resetting.
        tap.reset()
        assertNull(tap.tap(0L))
        assertEquals(MIN_BPM, tap.tap(2_000L))

        // Pause longer than resetAfterMillis (2500 ms) starts a fresh measurement.
        assertNull(tap.tap(5_000L))
        assertEquals(MAX_BPM, tap.tap(5_100L))

        // Non-increasing timestamp resets.
        assertNull(tap.tap(5_000L))
        assertEquals(MIN_BPM, tap.tap(7_500L))
    }

    @Test
    fun dialAngleAndPointerOffsetMapSymmetricallyAndClampGap() {
        assertEquals(120f, bpmToDialAngle(30), 0.001f)
        assertEquals(270f, bpmToDialAngle(135), 0.001f)
        assertEquals(420f, bpmToDialAngle(240), 0.001f)
        assertEquals(120f, bpmToDialAngle(10), 0.001f)
        assertEquals(420f, bpmToDialAngle(300), 0.001f)

        // Straight up is the midpoint (135 BPM), straight left is 72 BPM, straight right is 198 BPM.
        assertEquals(135, dialOffsetToBpm(0f, -100f))
        assertEquals(72, dialOffsetToBpm(-100f, 0f))
        assertEquals(198, dialOffsetToBpm(100f, 0f))
        // Endpoints of the 300-degree arc.
        assertEquals(30, dialOffsetToBpm(-50f, 86.6f))
        assertEquals(240, dialOffsetToBpm(50f, 86.6f))
        // Dead gap at the bottom clamps cleanly to each nearest end.
        assertEquals(30, dialOffsetToBpm(-20f, 100f))
        assertEquals(240, dialOffsetToBpm(20f, 100f))
        assertEquals(30, dialOffsetToBpm(0f, 100f))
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

        // Start a very slow beat at 30 BPM, then jump to 240 BPM and verify rapid response.
        val jumpWave = MetronomeWave(accent = shortArrayOf(100), beat = shortArrayOf(50))
        assertEquals(0, jumpWave.fill(chunk, bpm = 30, beatsPerMeasure = 4))
        var samplesWaited = chunk.size
        var jumpedBeat = -1
        while (jumpedBeat < 0 && samplesWaited < METRONOME_RATE) {
            jumpedBeat = jumpWave.fill(chunk, bpm = 240, beatsPerMeasure = 4)
            samplesWaited += chunk.size
        }
        assertEquals(1, jumpedBeat)
        assertTrue(samplesWaited <= samplesPerBeat(240) + chunk.size * 2)
    }
}
