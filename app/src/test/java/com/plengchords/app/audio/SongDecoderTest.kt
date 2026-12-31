package com.plengchords.app.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SongDecoderTest {
    private fun buffer(size: Int) = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())

    @Test
    fun `averages channels of 16-bit audio`() {
        val bytes = buffer(8)
        shortArrayOf(16384, 0, -32768, -32768).forEach { bytes.putShort(it) }
        bytes.flip()
        assertArrayEquals(floatArrayOf(0.25f, -1f), toMono(bytes, 2, isFloat = false), 0f)
    }

    @Test
    fun `averages channels of float audio`() {
        val bytes = buffer(16)
        floatArrayOf(0.5f, 0f, -1f, 1f).forEach { bytes.putFloat(it) }
        bytes.flip()
        assertArrayEquals(floatArrayOf(0.25f, 0f), toMono(bytes, 2, isFloat = true), 0f)
    }

    @Test
    fun `keeps the length when the rate changes inside a song`() {
        val song = SongBuffer(22_050)
        song.add(FloatArray(44_100), 44_100)
        song.add(FloatArray(48_000), 48_000)
        assertEquals(2 * 22_050, song.finish().size)
    }

    @Test
    fun `refuses songs over the limit`() {
        val song = SongBuffer(100)
        val minute = FloatArray(6_000)
        repeat(MAX_SONG_MINUTES) { song.add(minute, 100) }
        assertThrows(SongTooLongException::class.java) { song.add(minute, 100) }
    }
}
