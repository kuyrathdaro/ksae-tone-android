package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtaModelManagerTest {

    @Test
    fun `parses valid latest manifest and rejects missing or non-onnx entries`() {
        val json = """{
            "version": "v0.2.0",
            "name": "Ksae Tone v0.2.0",
            "engine_type": "onnx",
            "model_url": "/models/v0.2.0/model.onnx",
            "config_url": "/models/v0.2.0/config.json",
            "sha256": "ABCDEF0123",
            "notes": "Better slash chords"
        }"""
        assertEquals(
            OtaModelManifest(
                version = "v0.2.0",
                name = "Ksae Tone v0.2.0",
                engineType = "onnx",
                modelUrl = "/models/v0.2.0/model.onnx",
                configUrl = "/models/v0.2.0/config.json",
                sha256 = "abcdef0123",
                notes = "Better slash chords",
            ),
            parseLatestManifest(json),
        )
        assertNull(parseLatestManifest("""{"version": null, "model_url": "", "config_url": ""}"""))
        assertNull(
            parseLatestManifest(
                """{"version":"v1","engine_type":"tflite","model_url":"https://x/m","config_url":"https://x/c"}"""
            )
        )
        assertNull(parseLatestManifest("invalid json"))
    }

    @Test
    fun `resolves absolute and relative manifest urls respecting cleartext policy`() {
        assertEquals(
            "https://cdn.example.com/model.onnx",
            resolveManifestUrl("https://cdn.example.com/model.onnx", "https://api.example.com", allowCleartext = false),
        )
        assertNull(
            resolveManifestUrl("http://10.0.2.2:8000/model.onnx", "http://10.0.2.2:8000", allowCleartext = false),
        )
        assertEquals(
            "http://10.0.2.2:8000/models/v1/model.onnx",
            resolveManifestUrl("/models/v1/model.onnx", "http://10.0.2.2:8000", allowCleartext = true),
        )
        assertEquals(
            "https://api.example.com/v1/model.onnx",
            resolveManifestUrl("v1/model.onnx", "https://api.example.com", allowCleartext = false),
        )
        assertNull(resolveManifestUrl("ftp://api.example.com/m", "https://api.example.com", allowCleartext = true))
    }

    @Test
    fun `computes lowercase sha256 hex and sanitizes version directories`() {
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            sha256Hex("hello".toByteArray(Charsets.UTF_8)),
        )
        assertEquals("v0.2.0_beta", sanitizeVersionDirName("v0.2.0/beta"))
        assertEquals("v1__2", sanitizeVersionDirName("../v1..2"))
        assertEquals("model", sanitizeVersionDirName("..."))
    }
}
