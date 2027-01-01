package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Test

class ChordSegmentTest {
    private fun segments(vararg runs: Pair<String, Int>) = segmentsFromFrames(
        runs.flatMap { (chord, frames) -> List(frames) { chord } }, frameSeconds = 1.0, songSeconds = 100.0
    ).map { Triple(it.chord, it.startSeconds, it.endSeconds) }

    @Test
    fun `changes chord halfway between frames and reaches the end of the song`() {
        assertEquals(
            listOf(Triple("C", 0.0, 3.5), Triple("Am", 3.5, 100.0)),
            segments("C" to 4, "Am" to 4),
        )
    }

    @Test
    fun `adds short runs to the chord before them`() {
        assertEquals(listOf(Triple("C", 0.0, 100.0)), segments("C" to 4, "G" to 2, "C" to 4))
        assertEquals(
            listOf(Triple("C", 0.0, 5.5), Triple("G", 5.5, 100.0)),
            segments("C" to 4, "Am" to 1, "F" to 1, "G" to 3),
        )
    }

    @Test
    fun `replaces a short run at the start`() {
        assertEquals(listOf(Triple("C", 0.0, 100.0)), segments("N" to 1, "C" to 4))
        assertEquals(listOf(Triple("C", 0.0, 100.0)), segments("N" to 1, "G" to 1, "C" to 4))
        assertEquals(listOf(Triple("C", 0.0, 100.0)), segments("C" to 1))
        assertEquals(emptyList<Any>(), segments())
    }

    @Test
    fun `finds the chord at a time`() {
        val song = SampleChordDetector().detect(FloatArray(5 * 22_050))
        assertEquals(listOf("C", "G", "Am"), song.map { it.chord })
        assertEquals(5.0, song.last().endSeconds, 0.0)
        assertEquals(listOf(0, 0, 0, 1, 1, 2, 2), listOf(-1.0, 0.0, 1.9, 2.0, 3.999, 4.0, 60.0).map(song::indexAt))
        val single = listOf(ChordSegment(0.0, 2.0, "D"))
        assertEquals(listOf(0, 0, 0), listOf(-0.5, 0.0, 5.0).map(single::indexAt))
        assertEquals(-1, emptyList<ChordSegment>().indexAt(1.0))
    }

    @Test
    fun `reads the model settings`() {
        val json = """{"labels": ["N", "C"], "features": {"sample_rate": 22050, "hop_length": 2048},
            "model": {}, "metrics": {}}"""
        assertEquals(ModelConfig(listOf("N", "C"), 22_050, 2_048), ModelConfig.parse(json))
    }
}
