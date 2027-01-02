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

    @Test
    fun `reads structured v2 model settings`() {
        val json = """{
            "vocab": {
                "roots": ["N", "C", "G"],
                "qualities": ["N", "maj", "min", "7", "maj7", "hdim7"],
                "basses": ["N", "C", "G"]
            },
            "features": {"sample_rate": 22050, "hop_length": 2048},
            "model": {},
            "metrics": {}
        }"""
        val config = ModelConfig.parse(json)
        assertEquals(22_050, config.sampleRate)
        assertEquals(2_048, config.hopLength)
        assertEquals(
            StructuredVocab(
                roots = listOf("N", "C", "G"),
                qualities = listOf("N", "maj", "min", "7", "maj7", "hdim7"),
                basses = listOf("N", "C", "G"),
            ),
            config.vocab,
        )
    }

    @Test
    fun `decodes structured logits with basic probability merging and rich slash chords`() {
        val vocab = StructuredVocab(
            roots = listOf("N", "C", "G", "B"),
            qualities = listOf("N", "maj", "min", "7", "maj7", "hdim7"),
            basses = listOf("N", "C", "G", "B"),
        )
        // Single frame where maj (0.31) + 7 (0.28) + maj7 (0.21) beat min (0.20) in Basic mode.
        val rootLogits = floatArrayOf(-10f, 10f, -10f, -10f)
        val qualLogits = floatArrayOf(-10f, 0.4f, 0.0f, 0.3f, 0.05f, -10f)
        // Bass B has high probability (!= root C) -> rich chord should be C/B.
        val bassLogits = floatArrayOf(-10f, -10f, -10f, 10f)
        val (basic, rich) = decodeStructuredFrames(
            rootLogits, qualLogits, bassLogits, frames = 1, vocab = vocab, smoothFrames = 1,
        )
        assertEquals(listOf("C"), basic)
        assertEquals(listOf("C/B"), rich)

        // When bass is below threshold, slash note is omitted.
        val lowBass = floatArrayOf(0.1f, 0.1f, 0.1f, 0.2f)
        val (_, noSlash) = decodeStructuredFrames(
            rootLogits, qualLogits, lowBass, frames = 1, vocab = vocab,
            smoothFrames = 1, bassThreshold = 0.5f,
        )
        assertEquals(listOf("C"), noSlash)

        // Half-diminished quality formats as m7b5 in rich mode and minor in basic mode.
        val hdimRoot = floatArrayOf(-10f, -10f, -10f, 10f)
        val hdimQual = floatArrayOf(-10f, -10f, -10f, -10f, -10f, 10f)
        val hdimBass = floatArrayOf(-10f, -10f, -10f, 10f) // same as root -> no slash
        val (hdimBasic, hdimRich) = decodeStructuredFrames(
            hdimRoot, hdimQual, hdimBass, frames = 1, vocab = vocab, smoothFrames = 1,
        )
        assertEquals(listOf("Bm"), hdimBasic)
        assertEquals(listOf("Bm7b5"), hdimRich)

        // Triangular smoothing absorbs an isolated 1-frame spike inside a C run.
        val rSpike = floatArrayOf(
            -10f, 10f, -10f, -10f,
            -10f, 10f, -10f, -10f,
            -10f, -10f, 10f, -10f,
            -10f, 10f, -10f, -10f,
            -10f, 10f, -10f, -10f,
        )
        val qStable = FloatArray(5 * 6) { if (it % 6 == 1) 10f else -10f }
        val bStable = FloatArray(5 * 4) { if (it % 4 == 1) 10f else -10f }
        val (smoothedBasic, _) = decodeStructuredFrames(
            rSpike, qStable, bStable, frames = 5, vocab = vocab, smoothFrames = 5,
        )
        assertEquals(listOf("C", "C", "C", "C", "C"), smoothedBasic)
    }

    @Test
    fun `merges structured segments and absorbs short transients`() {
        val basic = listOf("C", "C", "C", "C", "G", "C", "C", "C", "C", "Am", "Am", "Am", "Am")
        val rich = listOf("Cmaj7", "Cmaj7", "Cmaj7", "Cmaj7", "G7", "Cmaj7", "Cmaj7", "Cmaj7", "Cmaj7", "Am", "Am", "Am", "Am")
        val merged = segmentsFromStructuredFrames(
            basicLabels = basic,
            richLabels = rich,
            frameSeconds = 0.25,
            songSeconds = 3.25,
            minDuration = 0.35,
        )
        assertEquals(
            listOf(
                ChordSegment(0.0, 2.125, "C", "Cmaj7"),
                ChordSegment(2.125, 3.25, "Am", "Am"),
            ),
            merged,
        )
    }
}
