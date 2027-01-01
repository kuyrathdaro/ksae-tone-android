package com.ksaetone.app.chords

import androidx.annotation.StringRes
import com.ksaetone.app.R

/** A repeating sequence of chords to drill in the chord trainer. */
data class ChordProgression(
    val id: String,
    @param:StringRes val name: Int,
    val level: ChordLevel,
    val chords: List<GuitarChord>,
) {
    init {
        require(chords.size >= 2)
    }
}

/** Curated guitar progressions grouped by [ChordLevel], with no adjacent repeated chords. */
val TRAINER_PROGRESSIONS: List<ChordProgression> = listOf(
    ChordProgression("pop", R.string.trainer_prog_pop, ChordLevel.Beginner, chords("G", "D", "Em", "C")),
    ChordProgression(
        "campfire",
        R.string.trainer_prog_campfire,
        ChordLevel.Beginner,
        chords("C", "G", "Am", "Em"),
    ),
    ChordProgression("rock", R.string.trainer_prog_rock, ChordLevel.Beginner, chords("A", "D", "E")),
    ChordProgression(
        "minor_walk",
        R.string.trainer_prog_minor_walk,
        ChordLevel.Beginner,
        chords("Am", "Dm", "E"),
    ),
    ChordProgression(
        "axis_f",
        R.string.trainer_prog_axis_f,
        ChordLevel.Intermediate,
        chords("C", "G", "Am", "F"),
    ),
    ChordProgression(
        "key_d",
        R.string.trainer_prog_key_d,
        ChordLevel.Intermediate,
        chords("D", "A", "Bm", "G"),
    ),
    ChordProgression(
        "blues_e",
        R.string.trainer_prog_blues_e,
        ChordLevel.Intermediate,
        chords("E7", "A7", "E7", "B7"),
    ),
    ChordProgression(
        "sevenths",
        R.string.trainer_prog_sevenths,
        ChordLevel.Intermediate,
        chords("Am7", "Dm7", "G7", "C"),
    ),
    ChordProgression(
        "maj7",
        R.string.trainer_prog_maj7,
        ChordLevel.Advanced,
        chords("Cmaj7", "Am7", "Fmaj7", "G"),
    ),
    ChordProgression(
        "sus",
        R.string.trainer_prog_sus,
        ChordLevel.Advanced,
        chords("Dsus2", "D", "Dsus4", "A7"),
    ),
)

/**
 * Progressions available at [level] and below, with [level]'s own progressions listed first so
 * switching difficulty surfaces them immediately.
 */
fun progressionsFor(level: ChordLevel): List<ChordProgression> =
    TRAINER_PROGRESSIONS
        .filter { it.level.ordinal <= level.ordinal }
        .sortedByDescending { it.level.ordinal }

/** Immutable practice state for one [progression] drill. */
data class TrainerSession(
    val progression: ChordProgression,
    val index: Int = 0,
    val completed: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val lastCheck: ChordCheck? = null,
) {
    val currentChord: GuitarChord get() = progression.chords[index]
    val nextChord: GuitarChord get() = progression.chords[(index + 1) % progression.chords.size]
    val currentShape: ChordShape get() = currentChord.shapes().first()

    fun onCheck(check: ChordCheck): TrainerSession = if (check.isRight) {
        val nextStreak = streak + 1
        copy(
            completed = completed + 1,
            streak = nextStreak,
            bestStreak = maxOf(bestStreak, nextStreak),
            lastCheck = check,
        )
    } else {
        copy(streak = 0, lastCheck = check)
    }

    fun advance(): TrainerSession = copy(
        index = (index + 1) % progression.chords.size,
        lastCheck = null,
    )

    fun skip(): TrainerSession = copy(
        index = (index + 1) % progression.chords.size,
        streak = 0,
        lastCheck = null,
    )

    fun withProgression(nextProgression: ChordProgression): TrainerSession =
        TrainerSession(progression = nextProgression)
}

private fun chords(vararg names: String): List<GuitarChord> =
    names.map { name -> checkNotNull(findChord(name)) { "Unknown chord: $name" } }
