package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongLoopTest {
    @Test
    fun toggleAtCyclesOffPendingActiveAndCleared() {
        val off = SongLoop()
        assertFalse(off.isActive)

        val pending = off.toggleAt(seconds = 4.0, songSeconds = 30.0)
        assertEquals(4.0, pending.startSeconds ?: -1.0, 0.0)
        assertNull(pending.endSeconds)
        assertFalse(pending.isActive)

        val active = pending.toggleAt(seconds = 12.0, songSeconds = 30.0)
        assertEquals(4.0, active.startSeconds ?: -1.0, 0.0)
        assertEquals(12.0, active.endSeconds ?: -1.0, 0.0)
        assertTrue(active.isActive)

        val cleared = active.toggleAt(seconds = 8.0, songSeconds = 30.0)
        assertNull(cleared.startSeconds)
        assertNull(cleared.endSeconds)
        assertFalse(cleared.isActive)
    }

    @Test
    fun markEndOrdersReversedEndpointsAndEnforcesMinimumSpan() {
        val reversed = SongLoop().markStart(20.0, 30.0).markEnd(5.0, 30.0)
        assertEquals(5.0, reversed.startSeconds ?: -1.0, 0.0)
        assertEquals(20.0, reversed.endSeconds ?: -1.0, 0.0)
        assertTrue(reversed.isActive)

        val tooShortMid = SongLoop().markStart(10.0, 30.0).markEnd(10.1, 30.0)
        assertEquals(10.0, tooShortMid.startSeconds ?: -1.0, 0.0001)
        assertEquals(10.0 + MIN_LOOP_SECONDS, tooShortMid.endSeconds ?: -1.0, 0.0001)

        val tooShortAtEnd = SongLoop().markStart(29.9, 30.0).markEnd(30.0, 30.0)
        assertEquals(30.0 - MIN_LOOP_SECONDS, tooShortAtEnd.startSeconds ?: -1.0, 0.0001)
        assertEquals(30.0, tooShortAtEnd.endSeconds ?: -1.0, 0.0001)

        val tinySong = SongLoop().markStart(0.1, 0.3).markEnd(0.2, 0.3)
        assertFalse(tinySong.isActive)
        assertNull(tinySong.startSeconds)
        assertNull(tinySong.endSeconds)
    }

    @Test
    fun containsSegmentAndShouldWrapRespectActiveLoopBounds() {
        val loop = SongLoop(startSeconds = 4.0, endSeconds = 8.0)
        assertTrue(loop.containsSegment(ChordSegment(4.0, 6.0, "C")))
        assertTrue(loop.containsSegment(ChordSegment(2.0, 5.0, "G")))
        assertTrue(loop.containsSegment(ChordSegment(7.0, 9.0, "Am")))
        assertFalse(loop.containsSegment(ChordSegment(0.0, 4.0, "F")))
        assertFalse(loop.containsSegment(ChordSegment(8.0, 10.0, "Dm")))

        assertFalse(loop.shouldWrap(7.99))
        assertTrue(loop.shouldWrap(8.0))
        assertTrue(loop.shouldWrap(9.5))

        val pending = SongLoop(startSeconds = 4.0, endSeconds = null)
        assertFalse(pending.containsSegment(ChordSegment(4.0, 6.0, "C")))
        assertFalse(pending.shouldWrap(10.0))
    }
}
