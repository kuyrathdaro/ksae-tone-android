package com.ksaetone.app.chords

import androidx.annotation.StringRes
import com.ksaetone.app.R
import kotlin.random.Random

/** What the ear trainer asks the user to identify. */
enum class EarMode { Chords, Intervals }

/** Ascending musical intervals from a minor second (1 semitone) to an octave (12 semitones). */
enum class EarInterval(val semitones: Int, @param:StringRes val label: Int) {
    MinorSecond(1, R.string.interval_m2),
    MajorSecond(2, R.string.interval_M2),
    MinorThird(3, R.string.interval_m3),
    MajorThird(4, R.string.interval_M3),
    PerfectFourth(5, R.string.interval_P4),
    Tritone(6, R.string.interval_TT),
    PerfectFifth(7, R.string.interval_P5),
    MinorSixth(8, R.string.interval_m6),
    MajorSixth(9, R.string.interval_M6),
    MinorSeventh(10, R.string.interval_m7),
    MajorSeventh(11, R.string.interval_M7),
    Octave(12, R.string.interval_P8),
}

const val EAR_CHOICE_COUNT = 4
internal const val EAR_MIN_ROOT_MIDI = 45
internal const val EAR_MAX_ROOT_MIDI = 57

data class EarChordQuestion(
    val target: GuitarChord,
    val choices: List<GuitarChord>,
)

data class EarIntervalQuestion(
    val rootMidi: Int,
    val target: EarInterval,
    val choices: List<EarInterval>,
)

/** Running score and consecutive correct streak for an ear-training session. */
data class EarScore(
    val correct: Int = 0,
    val total: Int = 0,
    val streak: Int = 0,
) {
    fun record(isCorrect: Boolean): EarScore = if (isCorrect) {
        copy(correct = correct + 1, total = total + 1, streak = streak + 1)
    } else {
        copy(total = total + 1, streak = 0)
    }
}

/** Builds a chord-recognition question with [EAR_CHOICE_COUNT] distinct choices from [level]. */
fun nextEarChordQuestion(
    level: ChordLevel,
    previous: GuitarChord? = null,
    random: Random = Random.Default,
): EarChordQuestion {
    val pool = level.chords
    require(pool.size >= EAR_CHOICE_COUNT) {
        "Chord level $level needs at least $EAR_CHOICE_COUNT chords"
    }
    val candidates = if (previous != null && pool.size > 1) {
        pool.filterNot { it == previous }
    } else {
        pool
    }
    val target = candidates[random.nextInt(candidates.size)]
    val distractors = pool.filterNot { it == target }.shuffled(random).take(EAR_CHOICE_COUNT - 1)
    return EarChordQuestion(
        target = target,
        choices = (distractors + target).shuffled(random),
    )
}

/** Builds an ascending interval-recognition question with [EAR_CHOICE_COUNT] distinct choices. */
fun nextEarIntervalQuestion(
    previous: EarInterval? = null,
    random: Random = Random.Default,
): EarIntervalQuestion {
    val pool = EarInterval.entries
    val candidates = if (previous != null && pool.size > 1) {
        pool.filterNot { it == previous }
    } else {
        pool
    }
    val target = candidates[random.nextInt(candidates.size)]
    val distractors = pool.filterNot { it == target }.shuffled(random).take(EAR_CHOICE_COUNT - 1)
    val rootMidi = random.nextInt(EAR_MIN_ROOT_MIDI, EAR_MAX_ROOT_MIDI + 1)
    return EarIntervalQuestion(
        rootMidi = rootMidi,
        target = target,
        choices = (distractors + target).shuffled(random),
    )
}
