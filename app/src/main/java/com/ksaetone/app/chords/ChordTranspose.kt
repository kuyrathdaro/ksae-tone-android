package com.ksaetone.app.chords

/** Highest capo fret offered on the song screen. */
const val MAX_CAPO = 7

/** Moves this chord by [semitones], wrapping around the octave. */
fun GuitarChord.transpose(semitones: Int): GuitarChord =
    copy(root = Math.floorMod(root + semitones, 12))

/**
 * The chord shape to play with a capo on [capo] so that it sounds like [label], or null for
 * [NO_CHORD] and labels that are not in the chord library. Slash chords (e.g. `G/B`) fall back
 * to their main chord shape.
 */
fun chordForCapo(label: String, capo: Int): GuitarChord? {
    if (label == NO_CHORD) return null
    val direct = findChord(label)
    val chord = direct ?: SLASH_CHORD.matchEntire(label)?.let { findChord(it.groupValues[1]) }
        ?: return null
    return if (capo == 0) chord else chord.transpose(-capo)
}

/**
 * Displays [label] shifted down by [capo] semitones using [spelling]. Unknown extended or slash
 * chords are shifted by root (and bass note) when parseable, and [NO_CHORD] is kept unchanged.
 */
fun transposeChordLabel(
    label: String,
    capo: Int,
    spelling: Spelling = Spelling.Sharps,
): String {
    if (label == NO_CHORD) return label
    findChord(label)?.let { chord ->
        return spelling.nameOf(if (capo == 0) chord else chord.transpose(-capo))
    }
    if (capo == 0) return label
    val slash = SLASH_CHORD.matchEntire(label)
    if (slash != null) {
        val main = shiftPrefixedChord(slash.groupValues[1], -capo, spelling) ?: return label
        val bass = shiftRoot(slash.groupValues[2], -capo, spelling) ?: return label
        return "$main/$bass"
    }
    return shiftPrefixedChord(label, -capo, spelling) ?: label
}

/**
 * Picks the capo fret in `0..MAX_CAPO` that turns the most song time into open (or first-position)
 * shapes, breaking ties in favor of the lowest fret.
 */
fun suggestCapo(segments: List<ChordSegment>): Int {
    val weights = HashMap<GuitarChord, Double>()
    for (segment in segments) {
        if (segment.chord == NO_CHORD) continue
        val chord = findChord(segment.chord) ?: continue
        val duration = (segment.endSeconds - segment.startSeconds).coerceAtLeast(0.0)
        weights[chord] = (weights[chord] ?: 0.0) + duration
    }
    if (weights.isEmpty()) return 0

    var bestCapo = 0
    var bestScore = -1.0
    for (capo in 0..MAX_CAPO) {
        var score = 0.0
        for ((chord, duration) in weights) {
            val shape = chord.transpose(-capo).shapes().first()
            score += when {
                shape.hasOpenStrings -> duration * OPEN_SHAPE_WEIGHT
                shape.position == 1 -> duration * FIRST_FRET_WEIGHT
                else -> 0.0
            }
        }
        if (score > bestScore + SCORE_EPSILON) {
            bestScore = score
            bestCapo = capo
        }
    }
    return bestCapo
}

/**
 * Index of the next distinct sounding chord after [current], skipping [NO_CHORD] segments and
 * repeats of the current chord, or -1 if none remain.
 */
fun nextChordIndex(segments: List<ChordSegment>, current: Int, rich: Boolean = false): Int {
    if (segments.isEmpty()) return -1
    fun labelOf(segment: ChordSegment) = if (rich) segment.richChord else segment.chord
    val currentChord = segments.getOrNull(current)?.let(::labelOf)
    val start = if (current < 0) 0 else current + 1
    for (i in start until segments.size) {
        val chord = labelOf(segments[i])
        if (chord != NO_CHORD && chord != currentChord) return i
    }
    return -1
}

private fun shiftPrefixedChord(text: String, semitones: Int, spelling: Spelling): String? {
    val match = ROOT_PREFIX.matchEntire(text) ?: return null
    val shifted = shiftRoot(match.groupValues[1], semitones, spelling) ?: return null
    return shifted + match.groupValues[2]
}

private fun shiftRoot(rootText: String, semitones: Int, spelling: Spelling): String? {
    val normalized = rootText.replace('\u266F', '#').replace('\u266D', 'b')
    val pitch = findChord(normalized)?.root ?: return null
    return spelling.nameOf(Math.floorMod(pitch + semitones, 12))
}

private val SLASH_CHORD = Regex("^(.+)/([A-Ga-g][#b\u266F\u266D]?)$")
private val ROOT_PREFIX = Regex("^([A-Ga-g][#b\u266F\u266D]?)(.*)$")

private const val OPEN_SHAPE_WEIGHT = 3.0
private const val FIRST_FRET_WEIGHT = 1.0
private const val SCORE_EPSILON = 1e-6
