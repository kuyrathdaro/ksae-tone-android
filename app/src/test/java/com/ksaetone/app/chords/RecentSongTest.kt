package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentSongTest {
    private val sampleChords = listOf(
        ChordSegment(0.0, 2.0, "C"),
        ChordSegment(2.0, 4.0, "G"),
        ChordSegment(4.0, 6.0, "Am"),
    )

    private fun song(
        uri: String,
        title: String = "Song",
        isSample: Boolean = true,
        capo: Int = 0,
        speed: Float = 1f,
        chords: List<ChordSegment> = sampleChords,
        openedAtMillis: Long = 100L,
    ) = RecentSong(
        uri = uri,
        title = title,
        seconds = 6.0,
        chords = chords,
        isSample = isSample,
        capo = capo,
        speed = speed,
        openedAtMillis = openedAtMillis,
    )

    @Test
    fun jsonRoundTripPreservesFieldsAndClampsOutOfRangeValues() {
        val original = listOf(
            song(
                uri = "content://songs/1",
                title = "Campfire",
                isSample = false,
                capo = 3,
                speed = 0.75f,
                openedAtMillis = 12345L,
            ),
            song(
                uri = "content://songs/2",
                title = "Clamped",
                isSample = true,
                capo = 99,
                speed = 0.1f,
                openedAtMillis = 67890L,
            ),
        )
        val decoded = decodeRecentSongs(encodeRecentSongs(original))
        assertEquals(2, decoded.size)
        assertEquals(original[0], decoded[0])
        assertEquals(MAX_CAPO, decoded[1].capo)
        assertEquals(0.5f, decoded[1].speed, 0.0001f)
    }

    @Test
    fun decodeHandlesBlankAndMalformedJsonSafely() {
        assertEquals(emptyList<RecentSong>(), decodeRecentSongs(""))
        assertEquals(emptyList<RecentSong>(), decodeRecentSongs("not json"))
        val mixed = """
            [
              {"uri": "", "title": "No URI", "seconds": 10.0},
              {"uri": "content://ok", "title": "Valid", "seconds": 4.0, "capo": 2, "speed": 0.85,
               "isSample": false, "chords": [[0.0, 2.0, "C"], [3.0, 2.0, "bad"], [2.0, 4.0, "G"]]},
              "bad element"
            ]
        """.trimIndent()
        val decoded = decodeRecentSongs(mixed)
        assertEquals(1, decoded.size)
        assertEquals("content://ok", decoded[0].uri)
        assertEquals(listOf(ChordSegment(0.0, 2.0, "C"), ChordSegment(2.0, 4.0, "G")), decoded[0].chords)
        assertEquals(2, decoded[0].capo)
        assertEquals(0.85f, decoded[0].speed, 0.0001f)
    }

    @Test
    fun upsertDeduplicatesReordersAndCapsList() {
        val list = (1..MAX_RECENT_SONGS + 2).fold(emptyList<RecentSong>()) { acc, i ->
            acc.upsertRecent(song("content://songs/$i", title = "Song $i"))
        }
        assertEquals(MAX_RECENT_SONGS, list.size)
        assertEquals("content://songs/${MAX_RECENT_SONGS + 2}", list.first().uri)

        val updated = list.upsertRecent(song("content://songs/5", title = "Song 5 Updated"))
        assertEquals(MAX_RECENT_SONGS, updated.size)
        assertEquals("content://songs/5", updated.first().uri)
        assertEquals("Song 5 Updated", updated.first().title)
        assertEquals(1, updated.count { it.uri == "content://songs/5" })
    }

    @Test
    fun updatePracticeAndRemovePreserveOrder() {
        val list = listOf(song("content://a"), song("content://b"), song("content://c"))
        val practiced = list.updatePractice("content://b", capo = 4, speed = 0.85f)
        assertEquals(listOf("content://a", "content://b", "content://c"), practiced.map { it.uri })
        assertEquals(0, practiced[0].capo)
        assertEquals(4, practiced[1].capo)
        assertEquals(0.85f, practiced[1].speed, 0.0001f)

        val removed = practiced.removeRecent("content://b")
        assertEquals(listOf("content://a", "content://c"), removed.map { it.uri })
    }

    @Test
    fun canReuseChordsMatchesDetectorModeAndRequiresChords() {
        assertTrue(song("content://sample", isSample = true).canReuseChords(detectorIsSample = true))
        assertFalse(song("content://sample", isSample = true).canReuseChords(detectorIsSample = false))
        assertTrue(song("content://real", isSample = false).canReuseChords(detectorIsSample = false))
        assertFalse(song("content://real", isSample = false).canReuseChords(detectorIsSample = true))
        assertFalse(
            song("content://empty", isSample = false, chords = emptyList())
                .canReuseChords(detectorIsSample = false)
        )
    }

    @Test
    fun preservesRichChordsAndOnlineSourceAcrossModes() {
        val rich = listOf(
            ChordSegment(0.0, 2.0, "G", "G/B"),
            ChordSegment(2.0, 4.0, "Am", "Am"),
        )
        val original = listOf(
            RecentSong(
                uri = "content://songs/online",
                title = "Online Song",
                seconds = 4.0,
                chords = rich,
                isSample = false,
                isOnline = true,
            ),
        )
        val decoded = decodeRecentSongs(encodeRecentSongs(original))
        assertEquals(original, decoded)
        assertTrue(decoded[0].canReuseChords(detectorIsSample = true, mode = AnalysisMode.Online, onlineAvailable = true))
        assertTrue(decoded[0].canReuseChords(detectorIsSample = true, mode = AnalysisMode.Offline, onlineAvailable = false))

        val sample = song("content://sample", isSample = true)
        assertFalse(sample.canReuseChords(detectorIsSample = true, mode = AnalysisMode.Online, onlineAvailable = true))
        assertFalse(sample.canReuseChords(detectorIsSample = true, mode = AnalysisMode.Auto, onlineAvailable = true))
        assertTrue(sample.canReuseChords(detectorIsSample = true, mode = AnalysisMode.Auto, onlineAvailable = false))

        val onDevice = song("content://device", isSample = false)
        assertFalse(onDevice.canReuseChords(detectorIsSample = false, mode = AnalysisMode.Online, onlineAvailable = true))
        assertTrue(onDevice.canReuseChords(detectorIsSample = false, mode = AnalysisMode.Auto, onlineAvailable = true))
    }

    @Test
    fun roundTripsSongMetadataAndWaveform() {
        val original = listOf(
            song(
                uri = "content://meta",
                isSample = false,
            ).copy(
                isOnline = true,
                keyLabel = "G",
                bpm = 96.4,
                musicStartSeconds = 3.5,
                waveform = listOf(0.0f, 0.25f, 1.0f, 0.5f),
            ),
        )
        val decoded = decodeRecentSongs(encodeRecentSongs(original))
        assertEquals(original, decoded)
    }
}
