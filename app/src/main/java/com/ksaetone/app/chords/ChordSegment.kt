package com.ksaetone.app.chords

/**
 * One chord and when it sounds. [chord] is the Basic label (`C`, `F#m`, or [NO_CHORD]);
 * [richChord] holds the full quality and slash bass (`Cmaj7`, `G/B`, `Bm7b5`) when available.
 */
data class ChordSegment(
    val startSeconds: Double,
    val endSeconds: Double,
    val chord: String,
    val richChord: String = chord,
)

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

/**
 * Groups aligned Basic and Rich frame predictions into gapless [ChordSegment]s, absorbing
 * transient segments shorter than [minDuration] into their longer neighbor (mirroring
 * `ksae_tone.decode.merge_segments`).
 */
internal fun segmentsFromStructuredFrames(
    basicLabels: List<String>,
    richLabels: List<String>,
    frameSeconds: Double,
    songSeconds: Double,
    minDuration: Double = 0.35,
): List<ChordSegment> {
    val count = minOf(basicLabels.size, richLabels.size)
    if (count == 0 || songSeconds <= 0.0) return emptyList()

    var segments = mutableListOf<ChordSegment>()
    var runStart = 0
    for (i in 1..count) {
        if (i < count &&
            basicLabels[i] == basicLabels[runStart] &&
            richLabels[i] == richLabels[runStart]
        ) {
            continue
        }
        val start = if (runStart == 0) 0.0 else minOf(songSeconds, (runStart - 0.5) * frameSeconds)
        val end = if (i == count) songSeconds else minOf(songSeconds, (i - 0.5) * frameSeconds)
        segments += ChordSegment(start, end, basicLabels[runStart], richLabels[runStart])
        runStart = i
    }

    if (minDuration > 0.0) {
        while (segments.size > 1) {
            val shortest = segments.indices.minBy { segments[it].endSeconds - segments[it].startSeconds }
            val shortestSeg = segments[shortest]
            if (shortestSeg.endSeconds - shortestSeg.startSeconds >= minDuration) break
            segments.removeAt(shortest)
            val leftLen = if (shortest > 0) {
                segments[shortest - 1].endSeconds - segments[shortest - 1].startSeconds
            } else {
                -1.0
            }
            val rightLen = if (shortest < segments.size) {
                segments[shortest].endSeconds - segments[shortest].startSeconds
            } else {
                -1.0
            }
            if (leftLen >= rightLen) {
                segments[shortest - 1] = segments[shortest - 1].copy(endSeconds = shortestSeg.endSeconds)
            } else {
                segments[shortest] = segments[shortest].copy(startSeconds = shortestSeg.startSeconds)
            }
            segments = coalesceSegments(segments)
        }
    }
    return segments
}

private fun coalesceSegments(segments: List<ChordSegment>): MutableList<ChordSegment> {
    val merged = mutableListOf<ChordSegment>()
    for (seg in segments) {
        val last = merged.lastOrNull()
        if (last != null && last.chord == seg.chord && last.richChord == seg.richChord) {
            merged[merged.lastIndex] = last.copy(endSeconds = seg.endSeconds)
        } else {
            merged += seg
        }
    }
    return merged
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
