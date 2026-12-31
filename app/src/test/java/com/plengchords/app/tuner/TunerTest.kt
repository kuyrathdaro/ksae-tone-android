package com.plengchords.app.tuner

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TunerTest {
    private val tuner = Tuner()

    private fun GuitarString.off(cents: Double) = frequency() * 2.0.pow(cents / 1200)

    private fun hear(frequency: Double?, times: Int = 5): TunerReading? {
        var reading: TunerReading? = null
        repeat(times) { reading = tuner.add(frequency) }
        return reading
    }

    @Test
    fun stringsHaveStandardFrequencies() {
        val expected = listOf(82.41, 110.0, 146.83, 196.0, 246.94, 329.63)
        GuitarString.entries.zip(expected).forEach { (string, frequency) ->
            assertEquals(frequency, string.frequency(), 0.01)
        }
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
        TunerReading(GuitarString.A, GuitarString.A.off(cents), GuitarString.A.frequency())

    @Test
    fun isInTuneWithinFiveCents() {
        assertTrue(reading(4.9).isInTune)
        assertTrue(reading(-4.9).isInTune)
        assertFalse(reading(5.1).isInTune)
        assertFalse(reading(-5.1).isInTune)
    }

    @Test
    fun lockComparesOnlyWithThatStringAndDropsTheOldReading() {
        hear(GuitarString.A.frequency())
        tuner.lockedString = GuitarString.D
        assertNull(tuner.add(null))
        val reading = hear(GuitarString.A.frequency())!!
        assertEquals(GuitarString.D, reading.string)
        assertEquals(-500.0, reading.cents, 0.001)

        tuner.lockedString = null
        assertEquals(GuitarString.A, hear(GuitarString.A.frequency())!!.string)
    }

    @Test
    fun strayPitchDoesNotMoveTheReading() {
        val steady = hear(GuitarString.G.frequency())
        assertEquals(steady, tuner.add(GuitarString.HighE.frequency()))
        assertEquals(steady, hear(GuitarString.G.frequency()))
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
        val steady = hear(GuitarString.D.frequency())
        assertEquals(steady, hear(null, times = 20))
        assertNull(tuner.add(null))
    }

    @Test
    fun measuresFromTheChosenReferencePitch() {
        tuner.a4 = 432
        val reading = hear(GuitarString.A.frequency())!!
        assertEquals(108.0, reading.target, 0.001)
        assertEquals(110.0, reading.frequency, 0.001)
        assertEquals(31.8, reading.cents, 0.1)
        tuner.reset()
        assertTrue(hear(108.0)!!.isInTune)
    }

    @Test
    fun marksStringOnceItStaysInTune() {
        hear(GuitarString.A.frequency(), times = 8)
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
        hear(GuitarString.A.frequency(), times = 10)
        assertEquals(setOf(GuitarString.A), tuner.tuned)
        hear(GuitarString.D.frequency(), times = 20)
        assertEquals(setOf(GuitarString.A, GuitarString.D), tuner.tuned)
    }

    @Test
    fun removesMarkWhenStringSlipsButNotForOtherNotes() {
        hear(GuitarString.A.frequency(), times = 20)
        hear(GuitarString.A.off(100.0), times = 20)
        assertEquals(setOf(GuitarString.A), tuner.tuned)
        hear(GuitarString.A.off(-20.0), times = 20)
        assertEquals(emptySet<GuitarString>(), tuner.tuned)
    }

    @Test
    fun newReferencePitchClearsMarks() {
        hear(GuitarString.A.frequency(), times = 20)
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
