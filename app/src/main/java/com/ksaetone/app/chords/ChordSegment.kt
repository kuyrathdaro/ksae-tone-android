package com.ksaetone.app.chords

/** One chord and when it sounds. [chord] is a model label such as `C`, `F#m` or [NO_CHORD]. */
data class ChordSegment(val startSeconds: Double, val endSeconds: Double, val chord: String)

const val NO_CHORD = "N"

/** Shorter runs than this are taken for detection noise: three frames are about 0.28 seconds. */
private const val MIN_FRAMES = 3

/**
 * Joins per-frame chords into segments that cover the whole song.
 *
 * Frame i is centred on `i * frameSeconds`, so a change between two frames falls halfway between
 * their centres. Runs shorter than [MIN_FRAMES] are added to the chord before them.
 */
fun segmentsFromFrames(
    chords: List<String>,
    frameSeconds: Double,
    songSeconds: Double,
): List<ChordSegment> {
    val starts = mutableListOf<Pair<Int, String>>()
    var runStart = 0
    for (i in 1..chords.size) {
        if (i < chords.size && chords[i] == chords[runStart]) continue
        val longEnough = i - runStart >= MIN_FRAMES
        if ((longEnough || starts.isEmpty()) && starts.lastOrNull()?.second != chords[runStart]) {
            // A short run at the very start has no chord before it, so the next one replaces it.
            if (starts.size == 1 && runStart < MIN_FRAMES) starts.clear()
            starts += (if (starts.isEmpty()) 0 else runStart) to chords[runStart]
        }
        runStart = i
    }
    fun seconds(frame: Int) = if (frame == 0) 0.0 else (frame - 0.5) * frameSeconds
    return starts.mapIndexed { i, (frame, chord) ->
        val end = starts.getOrNull(i + 1)?.let { seconds(it.first) } ?: songSeconds
        ChordSegment(seconds(frame), end, chord)
    }
}

/** Index of the segment that sounds at [seconds], or -1 when there are none. */
fun List<ChordSegment>.indexAt(seconds: Double): Int {
    if (isEmpty()) return -1
    var low = 0
    var high = lastIndex
    while (low < high) {
        val mid = (low + high + 1) ushr 1
        if (this[mid].startSeconds <= seconds) low = mid else high = mid - 1
    }
    return low
}
