package com.ksaetone.app.chords

/** Shortest allowed A–B loop span, preventing rapid seek stuttering. */
const val MIN_LOOP_SECONDS = 0.5

/** A–B section loop markers for a song, in seconds. */
data class SongLoop(
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
) {
    /** True once both endpoints are set and span at least [MIN_LOOP_SECONDS]. */
    val isActive: Boolean
        get() {
            val a = startSeconds ?: return false
            val b = endSeconds ?: return false
            return b - a >= MIN_LOOP_SECONDS
        }

    /** Marks point A at [seconds] (clamped to the song) and clears any previous point B. */
    fun markStart(seconds: Double, songSeconds: Double): SongLoop {
        val maxTime = songSeconds.coerceAtLeast(0.0)
        return SongLoop(startSeconds = seconds.coerceIn(0.0, maxTime), endSeconds = null)
    }

    /**
     * Completes the loop using [seconds] as point B, swapping endpoints if needed and enforcing
     * [MIN_LOOP_SECONDS]. Clears the loop if the song itself is shorter than [MIN_LOOP_SECONDS].
     */
    fun markEnd(seconds: Double, songSeconds: Double): SongLoop {
        if (songSeconds < MIN_LOOP_SECONDS) return SongLoop()
        val anchor = (startSeconds ?: return markStart(seconds, songSeconds)).coerceIn(0.0, songSeconds)
        val clicked = seconds.coerceIn(0.0, songSeconds)
        var start = minOf(anchor, clicked)
        var end = maxOf(anchor, clicked)
        if (end - start < MIN_LOOP_SECONDS) {
            end = minOf(songSeconds, start + MIN_LOOP_SECONDS)
            start = maxOf(0.0, end - MIN_LOOP_SECONDS)
        }
        return SongLoop(startSeconds = start, endSeconds = end)
    }

    /** Cycles Off → Set A → Active A–B → Off at the given playback [seconds]. */
    fun toggleAt(seconds: Double, songSeconds: Double): SongLoop = when {
        startSeconds == null -> markStart(seconds, songSeconds)
        endSeconds == null -> markEnd(seconds, songSeconds)
        else -> SongLoop()
    }

    /** True when [segment] overlaps the active loop region. */
    fun containsSegment(segment: ChordSegment): Boolean {
        val a = startSeconds ?: return false
        val b = endSeconds ?: return false
        return isActive && segment.endSeconds > a + EPSILON && segment.startSeconds < b - EPSILON
    }

    /** True when playback at [positionSeconds] has reached or passed the end of an active loop. */
    fun shouldWrap(positionSeconds: Double): Boolean {
        val b = endSeconds ?: return false
        return isActive && positionSeconds >= b
    }

    private companion object {
        const val EPSILON = 1e-6
    }
}
