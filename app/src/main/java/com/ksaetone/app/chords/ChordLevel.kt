package com.ksaetone.app.chords

/** How many chords the user wants to see. Each level has all the chords of the one before it. */
enum class ChordLevel(private val kinds: Set<ChordKind>, private val onlyOpen: Boolean = false) {
    /** Major and minor chords with open strings, which every beginner learns first. */
    Beginner(setOf(ChordKind.Major, ChordKind.Minor), onlyOpen = true),

    /** Adds barre chords, which need a finger across the neck, and sevenths. */
    Intermediate(
        setOf(ChordKind.Major, ChordKind.Minor, ChordKind.Seventh, ChordKind.MinorSeventh)
    ),

    /** All of them. */
    Advanced(ChordKind.entries.toSet());

    val chords: List<GuitarChord> by lazy {
        ALL_CHORDS.filter { it.kind in kinds && (!onlyOpen || it.shapes().first().hasOpenStrings) }
    }

    /** The roots to offer next to [shown], which a search may have found on another level. */
    fun roots(shown: GuitarChord): List<Int> =
        (chords.map { it.root } + shown.root).distinct().sorted()

    /** The kinds to offer on the root of [shown]. */
    fun kinds(shown: GuitarChord): List<ChordKind> =
        (chords.filter { it.root == shown.root }.map { it.kind } + shown.kind).distinct().sorted()

    /** The chord on this level that comes closest to [wanted]. */
    fun nearest(wanted: GuitarChord): GuitarChord =
        chords.find { it == wanted }
            ?: chords.find { it.root == wanted.root }
            ?: chords.first()
}
