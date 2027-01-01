package com.ksaetone.app.tuner

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerTest {
    private val tuner = Tuner()

    private fun GuitarString.off(cents: Double) =
        Tuning.Standard.frequency(this) * 2.0.pow(cents / 1200)

    private fun hear(frequency: Double?, times: Int = 5): TunerReading? {
        var reading: TunerReading? = null
        repeat(times) { reading = tuner.add(frequency) }
        return reading
    }

    @Test
    fun stringsHaveStandardFrequencies() {
        val expected = listOf(82.41, 110.0, 146.83, 196.0, 246.94, 329.63)
        GuitarString.entries.zip(expected).forEach { (string, frequency) ->
            assertEquals(frequency, Tuning.Standard.frequency(string), 0.01)
        }
    }

    @Test
    fun tuningsHaveTheirNotes() {
        fun names(tuning: Tuning) =
            GuitarString.entries.joinToString(" ") { tuning.letter(it) + tuning.octave(it) }
        assertEquals("E2 A2 D3 G3 B3 E4", names(Tuning.Standard))
        assertEquals("D2 A2 D3 G3 B3 E4", names(Tuning.DropD))
        assertEquals(
            "E2 A2 D3 G3 B3 E4".replace(Regex("[A-G]")) { it.value + "\u266D" },
            names(Tuning.HalfStepDown),
        )
        assertEquals("D2 G2 D3 G3 B3 D4", names(Tuning.OpenG))
        assertEquals(listOf(0, null, -1, null), Tuning.entries.map { it.shift })
    }

    @Test
    fun findsEveryStringOfEveryTuning() {
        for (tuning in Tuning.entries) {
            tuner.tuning = tuning
            for (string in GuitarString.entries) {
                tuner.reset()
                val reading = hear(tuning.frequency(string), times = 20)!!
                assertEquals(string, reading.string)
                assertTrue(reading.isInTune)
            }
            assertEquals(GuitarString.entries.toSet(), tuner.tuned)
        }
    }

    @Test
    fun anotherTuningClearsMarksAndMovesTheTarget() {
        hear(Tuning.Standard.frequency(GuitarString.LowE), times = 20)
        tuner.tuning = Tuning.DropD
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
        val reading = hear(Tuning.Standard.frequency(GuitarString.LowE))!!
        assertEquals(GuitarString.LowE, reading.string)
        assertEquals(200.0, reading.cents, 0.001)
    }

    @Test
    fun picksNearestStringAndSaysHowFarOffItIs() {
        for (string in GuitarString.entries) {
            for (cents in listOf(-190.0, -20.0, 0.0, 20.0, 190.0)) {
                tuner.reset()
                val reading = hear(string.off(cents))!!
                assertEquals(string, reading.string)
                assertEquals(cents, reading.cents, 0.001)
            }
        }
    }

    private fun reading(cents: Double) =
        TunerReading(GuitarString.A, GuitarString.A.off(cents), GuitarString.A.off(0.0))

    @Test
    fun isInTuneWithinFiveCents() {
        assertTrue(reading(4.9).isInTune)
        assertTrue(reading(-4.9).isInTune)
        assertFalse(reading(5.1).isInTune)
        assertFalse(reading(-5.1).isInTune)
    }

    @Test
    fun lockComparesOnlyWithThatStringAndDropsTheOldReading() {
        hear(Tuning.Standard.frequency(GuitarString.A))
        tuner.lockedString = GuitarString.D
        assertNull(tuner.add(null))
        val reading = hear(Tuning.Standard.frequency(GuitarString.A))!!
        assertEquals(GuitarString.D, reading.string)
        assertEquals(-500.0, reading.cents, 0.001)

        tuner.lockedString = null
        assertEquals(GuitarString.A, hear(Tuning.Standard.frequency(GuitarString.A))!!.string)
    }

    @Test
    fun strayPitchDoesNotMoveTheReading() {
        val steady = hear(Tuning.Standard.frequency(GuitarString.G))
        assertEquals(steady, tuner.add(Tuning.Standard.frequency(GuitarString.HighE)))
        assertEquals(steady, hear(Tuning.Standard.frequency(GuitarString.G)))
    }

    @Test
    fun followsStringWhileItIsBeingTightened() {
        var reading: TunerReading? = null
        for (cents in -150..0 step 5) reading = tuner.add(GuitarString.B.off(cents.toDouble()))
        assertEquals(GuitarString.B, reading!!.string)
        assertEquals(-10.0, reading.cents, 0.001)
    }

    @Test
    fun keepsReadingBrieflyAfterTheStringFades() {
        val steady = hear(Tuning.Standard.frequency(GuitarString.D))
        assertEquals(steady, hear(null, times = 20))
        assertNull(tuner.add(null))
    }

    @Test
    fun measuresFromTheChosenReferencePitch() {
        tuner.a4 = 432
        val reading = hear(Tuning.Standard.frequency(GuitarString.A))!!
        assertEquals(108.0, reading.target, 0.001)
        assertEquals(110.0, reading.frequency, 0.001)
        assertEquals(31.8, reading.cents, 0.1)
        tuner.reset()
        assertTrue(hear(108.0)!!.isInTune)
    }

    @Test
    fun marksStringOnceItStaysInTune() {
        hear(Tuning.Standard.frequency(GuitarString.A), times = 8)
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
        hear(Tuning.Standard.frequency(GuitarString.A), times = 10)
        assertEquals(setOf(GuitarString.A), tuner.tuned)
        hear(Tuning.Standard.frequency(GuitarString.D), times = 20)
        assertEquals(setOf(GuitarString.A, GuitarString.D), tuner.tuned)
    }

    @Test
    fun removesMarkWhenStringSlipsButNotForOtherNotes() {
        hear(Tuning.Standard.frequency(GuitarString.A), times = 20)
        hear(GuitarString.A.off(100.0), times = 20)
        assertEquals(setOf(GuitarString.A), tuner.tuned)
        hear(GuitarString.A.off(-20.0), times = 20)
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
    }

    @Test
    fun newReferencePitchClearsMarks() {
        hear(Tuning.Standard.frequency(GuitarString.A), times = 20)
        tuner.a4 = 432
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
    }

    @Test
    fun pegsTurnTheWayTheirSideNeeds() {
        for (string in GuitarString.entries) {
            val isLeft = string.number > 3
            assertEquals(isLeft, GuitarType.Acoustic.turnsUp(string, tighten = true))
            assertEquals(!isLeft, GuitarType.Acoustic.turnsUp(string, tighten = false))
            assertTrue(GuitarType.Electric.turnsUp(string, tighten = true))
            assertFalse(GuitarType.Electric.turnsUp(string, tighten = false))
        }
    }
}
