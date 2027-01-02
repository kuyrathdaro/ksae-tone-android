package com.ksaetone.app.chords

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteChordAnalyzerTest {

    @Test
    fun `parses saved analysis mode with Auto fallback`() {
        assertEquals(AnalysisMode.Auto, AnalysisMode.fromSavedName("Auto"))
        assertEquals(AnalysisMode.Offline, AnalysisMode.fromSavedName("Offline"))
        assertEquals(AnalysisMode.Online, AnalysisMode.fromSavedName("Online"))
        assertEquals(AnalysisMode.Auto, AnalysisMode.fromSavedName("Unknown"))
        assertEquals(AnalysisMode.Auto, AnalysisMode.fromSavedName(null))
    }

    @Test
    fun `selects effective API base URL respecting flavor override flag`() {
        assertEquals(
            "http://192.168.1.10:8000",
            effectiveApiBaseUrl(
                customUrl = "http://192.168.1.10:8000/",
                defaultUrl = "http://10.0.2.2:8000",
                allowCustomUrl = true,
            ),
        )
        assertEquals(
            "http://10.0.2.2:8000",
            effectiveApiBaseUrl(
                customUrl = "   ",
                defaultUrl = "http://10.0.2.2:8000/",
                allowCustomUrl = true,
            ),
        )
        assertEquals(
            "https://api.example.com",
            effectiveApiBaseUrl(
                customUrl = "http://192.168.1.10:8000",
                defaultUrl = "https://api.example.com/",
                allowCustomUrl = false,
            ),
        )
    }

    @Test
    fun `normalizes base URLs and restricts cleartext HTTP to debug`() {
        assertEquals("https://api.example.com", normalizeBaseUrl(" https://api.example.com/// ", allowCleartext = false))
        assertNull(normalizeBaseUrl("http://10.0.2.2:8000", allowCleartext = false))
        assertEquals("http://10.0.2.2:8000", normalizeBaseUrl("http://10.0.2.2:8000/", allowCleartext = true))
        assertNull(normalizeBaseUrl("", allowCleartext = true))
        assertNull(normalizeBaseUrl("https://", allowCleartext = true))
        assertNull(normalizeBaseUrl("ftp://api.example.com", allowCleartext = true))
    }

    @Test
    fun `resolves safe upload filenames with extensions from MIME types`() {
        assertEquals("track.mp4", resolveUploadFilename("folder/track.mp4", "video/mp4"))
        assertEquals("song.mp3", resolveUploadFilename("song.mp3", "audio/mpeg"))
        assertEquals("clip.mp4", resolveUploadFilename("clip", "video/mp4"))
        assertEquals("voice.m4a", resolveUploadFilename("voice", "audio/x-m4a"))
        assertEquals("take.wav", resolveUploadFilename("take", "audio/wav; charset=binary"))
        assertEquals("track.mp4", resolveUploadFilename("dir\\track.mp4", "video/mp4"))
        assertEquals("a_b_c.mp3", resolveUploadFilename("a\"b\nc", "audio/mpeg"))
        assertEquals("song.mp3", resolveUploadFilename(null, null))
    }

    @Test
    fun `parses health endpoint readiness`() {
        assertTrue(parseHealthReady("""{"status":"ok","model_loaded":true,"maintenance_mode":false}"""))
        assertFalse(parseHealthReady("""{"status":"ok","model_loaded":false,"maintenance_mode":false}"""))
        assertFalse(parseHealthReady("""{"status":"ok","model_loaded":true,"maintenance_mode":true}"""))
        assertFalse(parseHealthReady("""{"status":"error","model_loaded":true}"""))
        assertFalse(parseHealthReady("not json"))
    }

    @Test
    fun `parses ksae-tone-ai PR 5 analyze response`() {
        val json = """{
            "schema_version": "1.0",
            "duration": 4.5,
            "chords": [
                {"start": 0.0, "end": 2.0, "basic": "G", "rich": "G/B", "root": "G", "quality": "maj", "bass": "B", "confidence": 0.94},
                {"start": 2.0, "end": 4.5, "basic": "Am", "rich": null}
            ]
        }"""
        val result = parseAnalyzeResponse(json)
        assertEquals(4.5, result.durationSeconds, 0.0)
        assertEquals(
            listOf(
                ChordSegment(0.0, 2.0, "G", "G/B"),
                ChordSegment(2.0, 4.5, "Am", "Am"),
            ),
            result.chords,
        )
    }

    @Test(expected = IOException::class)
    fun `rejects empty remote chord list`() {
        parseAnalyzeResponse("""{"duration": 1.0, "chords": []}""")
    }

    @Test
    fun `parses key bpm music start and waveform from analyze response`() {
        val json = """{
            "duration": 12.0,
            "audio": {
                "bpm": 96.4,
                "music_start": 4.2,
                "key": {"tonic": "G", "mode": "major", "label": "G"}
            },
            "waveform": [0.0, 0.5, 1.4, -0.2, 0.8],
            "chords": [
                {"start": 0.0, "end": 4.2, "basic": "N", "rich": "N"},
                {"start": 4.2, "end": 12.0, "basic": "G", "rich": "G"}
            ]
        }"""
        val result = parseAnalyzeResponse(json)
        assertEquals("G", result.keyLabel)
        assertEquals(96.4, result.bpm!!, 0.001)
        assertEquals(4.2, result.musicStartSeconds!!, 0.001)
        assertEquals(listOf(0f, 0.5f, 1f, 0f, 0.8f), result.waveform)
    }

    @Test
    fun `extracts normalized waveform and detects intro length`() {
        assertEquals(emptyList<Float>(), extractWaveform(floatArrayOf(), bins = 4))
        assertEquals(listOf(0f, 0f), extractWaveform(floatArrayOf(0f, 0f, 0f, 0f), bins = 2))
        val wave = extractWaveform(floatArrayOf(0.25f, -0.5f, 0.0f, 1.0f), bins = 2)
        assertEquals(listOf(0.5f, 1f), wave)

        val noIntro = listOf(ChordSegment(0.0, 1.5, "N"), ChordSegment(1.5, 4.0, "C"))
        assertNull(detectMusicStart(noIntro))
        val withIntro = listOf(ChordSegment(0.0, 3.2, "N"), ChordSegment(3.2, 6.0, "Am"))
        assertEquals(3.2, detectMusicStart(withIntro)!!, 0.001)
    }
}
