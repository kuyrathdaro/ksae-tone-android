package com.ksaetone.app.chords

/** The names of the twelve notes from C up, spelled as the chord model spells them. */
val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private val FLAT_NAMES = listOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")

/** How to write the five notes that have two names. */
enum class Spelling(private val names: List<String>) {
    Sharps(NOTE_NAMES),
    Flats(FLAT_NAMES);

    /** The name of a [note] in semitones above C. */
    fun nameOf(note: Int): String = names[note]

    fun nameOf(chord: GuitarChord): String = names[chord.root] + chord.kind.suffix
}

/** A kind of chord, the basic ones first. [intervals] are its notes in semitones above the root. */
enum class ChordKind(val suffix: String, val intervals: List<Int>) {
    Major("", listOf(0, 4, 7)),
    Minor("m", listOf(0, 3, 7)),
    Seventh("7", listOf(0, 4, 7, 10)),
    Sus2("sus2", listOf(0, 2, 7)),
    Sus4("sus4", listOf(0, 5, 7)),
    MajorSeventh("maj7", listOf(0, 4, 7, 11)),
    MinorSeventh("m7", listOf(0, 3, 7, 10)),
}

/** A chord on [root], counted in semitones above C. */
data class GuitarChord(val root: Int, val kind: ChordKind) {
    /** The name as the chord model spells it. */
    val name: String get() = Spelling.Sharps.nameOf(this)

    /** The notes as semitones above C, root first. */
    val notes: List<Int> get() = kind.intervals.map { (root + it) % 12 }
}

/** All the chords that the app knows. */
val ALL_CHORDS: List<GuitarChord> =
    NOTE_NAMES.indices.flatMap { root -> ChordKind.entries.map { GuitarChord(root, it) } }

/** Other ways to write a kind of chord, in small letters. */
private val KIND_SPELLINGS = mapOf(
    ChordKind.Major to listOf("", "major", "maj"),
    ChordKind.Minor to listOf("m", "minor", "min"),
    ChordKind.Seventh to listOf("7", "dom7"),
    ChordKind.Sus2 to listOf("sus2"),
    ChordKind.Sus4 to listOf("sus4", "sus"),
    ChordKind.MajorSeventh to listOf("maj7", "major7"),
    ChordKind.MinorSeventh to listOf("m7", "minor7", "min7"),
)

private val SPELLINGS: Map<String, GuitarChord> = buildMap {
    for (chord in ALL_CHORDS) {
        for (root in setOf(NOTE_NAMES[chord.root], FLAT_NAMES[chord.root])) {
            for (kind in KIND_SPELLINGS.getValue(chord.kind)) put(root.lowercase() + kind, chord)
        }
    }
}

/** What the user typed, written the way [SPELLINGS] has it. */
private fun simplify(text: String): String {
    val compact = text.filterNot { it.isWhitespace() }
    // A capital M means major, and would be lost in small letters.
    val major = if (compact.drop(1).trimStart('#', 'b', '\u266F', '\u266D').matches(Regex("M7?"))) {
        compact.replace("M", "maj")
    } else {
        compact
    }
    return major.lowercase()
        .replace("sharp", "#").replace("flat", "b")
        .replace('\u266F', '#').replace('\u266D', 'b')
}

/** Finds the chord that [text] names, such as `Am`, `F# minor` or `Bbmaj7`, or null. */
fun findChord(text: String): GuitarChord? = SPELLINGS[simplify(text)]

/** Whether typing on could still turn [text] into the name of a chord. */
fun couldBeChord(text: String): Boolean = simplify(text).let { start ->
    SPELLINGS.keys.any { it.startsWith(start) }
}
