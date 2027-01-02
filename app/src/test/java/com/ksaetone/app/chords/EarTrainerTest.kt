package com.ksaetone.app.chords

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EarTrainerTest {
    @Test
    fun intervalsCoverAllTwelveAscendingSemitones() {
        assertEquals(12, EarInterval.entries.size)
        assertEquals((1..12).toList(), EarInterval.entries.map { it.semitones })
    }

    @Test
    fun earScoreTracksTotalsAndResetsStreakOnMiss() {
        var score = EarScore()
        score = score.record(true)
        assertEquals(EarScore(correct = 1, total = 1, streak = 1), score)
        score = score.record(true)
        assertEquals(EarScore(correct = 2, total = 2, streak = 2), score)
        score = score.record(false)
        assertEquals(EarScore(correct = 2, total = 3, streak = 0), score)
        score = score.record(true)
        assertEquals(EarScore(correct = 3, total = 4, streak = 1), score)
    }

    @Test
    fun chordQuestionsHaveFourUniqueChoicesAndAvoidPrevious() {
        val random = Random(42)
        for (level in ChordLevel.entries) {
            var previous: GuitarChord? = null
            repeat(15) {
                val question = nextEarChordQuestion(level, previous = previous, random = random)
                assertEquals(EAR_CHOICE_COUNT, question.choices.size)
                assertEquals(EAR_CHOICE_COUNT, question.choices.distinct().size)
                assertTrue(question.target in question.choices)
                assertTrue(question.choices.all { it in level.chords })
                if (previous != null) {
                    assertNotEquals(previous, question.target)
                }
                previous = question.target
            }
        }
    }

    @Test
    fun intervalQuestionsStayInRangeAndAvoidPrevious() {
        val random = Random(99)
        var previous: EarInterval? = null
        repeat(20) {
            val question = nextEarIntervalQuestion(previous = previous, random = random)
            assertEquals(EAR_CHOICE_COUNT, question.choices.size)
            assertEquals(EAR_CHOICE_COUNT, question.choices.distinct().size)
            assertTrue(question.target in question.choices)
            assertTrue(question.rootMidi in EAR_MIN_ROOT_MIDI..EAR_MAX_ROOT_MIDI)
            if (previous != null) {
                assertNotEquals(previous, question.target)
            }
            previous = question.target
        }
    }
}
