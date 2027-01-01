package com.ksaetone.app.chords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordTrainerTest {
    @Test
    fun allProgressionsAreValidAndMatchTheirLevel() {
        val ids = TRAINER_PROGRESSIONS.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        for (progression in TRAINER_PROGRESSIONS) {
            assertTrue(progression.id, progression.chords.size >= 2)
            for (i in progression.chords.indices) {
                val chord = progression.chords[i]
                assertTrue("${progression.id}:${chord.name}", chord.shapes().isNotEmpty())
                assertTrue(
                    "${progression.id}:${chord.name} in ${progression.level}",
                    chord in progression.level.chords,
                )
                val next = progression.chords[(i + 1) % progression.chords.size]
                assertNotEquals("${progression.id} adjacent repeat", chord, next)
            }
        }
    }

    @Test
    fun progressionsForLevelIncludesLowerLevelsAndOrdersCurrentFirst() {
        val beginner = progressionsFor(ChordLevel.Beginner)
        assertTrue(beginner.isNotEmpty())
        assertTrue(beginner.all { it.level == ChordLevel.Beginner })

        val intermediate = progressionsFor(ChordLevel.Intermediate)
        assertEquals(ChordLevel.Intermediate, intermediate.first().level)
        assertTrue(intermediate.any { it.level == ChordLevel.Beginner })
        assertTrue(intermediate.none { it.level == ChordLevel.Advanced })

        val advanced = progressionsFor(ChordLevel.Advanced)
        assertEquals(ChordLevel.Advanced, advanced.first().level)
        assertEquals(TRAINER_PROGRESSIONS.size, advanced.size)
    }

    @Test
    fun sessionTracksChecksStreaksWrapAroundAndSkip() {
        val progression = TRAINER_PROGRESSIONS.first()
        var session = TrainerSession(progression)
        val right = ChordCheck(session.currentShape, emptySet(), emptySet())
        val wrong = ChordCheck(session.currentShape, setOf(session.currentChord.root), emptySet())

        session = session.onCheck(right)
        assertEquals(1, session.completed)
        assertEquals(1, session.streak)
        assertEquals(1, session.bestStreak)
        assertEquals(right, session.lastCheck)

        session = session.advance()
        assertEquals(1, session.index)
        assertNull(session.lastCheck)

        session = session.onCheck(wrong)
        assertEquals(1, session.completed)
        assertEquals(0, session.streak)
        assertEquals(1, session.bestStreak)
        assertEquals(1, session.index)

        session = session.onCheck(right).advance()
        assertEquals(2, session.completed)
        assertEquals(1, session.streak)
        assertEquals(2, session.index)

        session = session.skip()
        assertEquals(0, session.streak)
        assertEquals(3, session.index)
        assertNull(session.lastCheck)

        session = session.advance()
        assertEquals(0, session.index)

        val switched = session.withProgression(TRAINER_PROGRESSIONS.last())
        assertEquals(TRAINER_PROGRESSIONS.last(), switched.progression)
        assertEquals(0, switched.index)
        assertEquals(0, switched.completed)
        assertEquals(0, switched.streak)
        assertEquals(0, switched.bestStreak)
        assertNull(switched.lastCheck)
    }
}
