package com.crsnow.skipjack.theory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A phone's accelerometer as one was measured: 403.18 readings a second, each the average of four taken at four times
 * that (so what's over half the rate folds down), timed to within 0.06 ms, with its noise and the pull of gravity.
 */
class FakeSensor(private val rate: Double = 403.18, seed: Long = 1) {
    /** A string plucked at [from] seconds: its pitch, how loud it is at first (m/s²), how stiff, and when it's damped. */
    class Note(val hz: Double, val from: Double = 0.5, val level: Double = 0.3, val stiff: Double = 1e-4, val until: Double = 1e9)

    class Reading(val nanos: Long, val x: Float, val y: Float, val z: Float)

    private val random = Random(seed)

    fun readings(seconds: Double, vararg notes: Note): List<Reading> = List((seconds * rate).toInt()) { i ->
        var v = 0.0
        for (part in 0 until 4) {
            val t = (i + part / 4.0) / rate
            for (n in notes) if (t in n.from..n.until) for (h in 1..10) {
                val hz = h * n.hz * sqrt((1 + n.stiff * h * h) / (1 + n.stiff))
                v += n.level / 4 / h * exp(-(t - n.from) * (0.5 + 0.1 * h)) * sin(2 * PI * hz * (t - n.from) + h)
            }
        }
        fun noise() = NOISE * random.nextGaussian()
        Reading(START + ((i / rate + 6e-5 * random.nextGaussian()) * 1e9).toLong(), (0.3 + 0.3 * v + noise()).toFloat(), (0.2 - 0.2 * v + noise()).toFloat(), (9.8 + v + noise()).toFloat())
    }

    companion object {
        /** An uptime of a few hours, as a phone's clock might say. */
        const val START = 32_633_841_641_449L
        /** The noise on each axis, m/s², over all the frequencies it can give. */
        const val NOISE = 0.02
    }
}

class MotionPitchTest {
    private val doubleBass = listOf(41.203, 55.0, 73.416, 97.999)
    private val guitar = listOf(82.407, 110.0, 146.832, 195.998, 246.942, 329.628)
    private fun Double.moved(cents: Double) = this * 2.0.pow(cents / 1200)

    private fun MotionPitch.feed(readings: List<FakeSensor.Reading>, each: (seconds: Double) -> Unit = {}) {
        for (r in readings) if (add(r.nanos, r.x, r.y, r.z)) each((r.nanos - FakeSensor.START) / 1e9)
    }

    @Test fun `a double bass' strings are read to a cent or two`() {
        for ((s, off) in listOf(0 to -17.0, 1 to 6.0, 2 to 31.0, 3 to -4.0)) {
            val pitch = MotionPitch(doubleBass)
            val hz = doubleBass[s].moved(off)
            pitch.feed(FakeSensor(seed = s + 1L).readings(2.5, FakeSensor.Note(hz)))
            val felt = pitch.felt
            assertNotNull("string $s", felt)
            assertEquals("string $s", s, felt!!.string)
            assertEquals("string $s, cents", 0.0, cents(felt.hz, hz), 2.0)
            assertTrue("string $s is sure", felt.sure)
        }
    }

    @Test fun `a partial folded down isn't another string's`() {
        // The guitar D's second partial, 294 Hz, shows at 109.5, a hair under its A; the E's and A's fold about too.
        for (s in 0..2) for (off in listOf(-9.0, 12.0)) {
            val pitch = MotionPitch(guitar)
            val hz = guitar[s].moved(off)
            pitch.feed(FakeSensor(seed = 7L + s).readings(2.5, FakeSensor.Note(hz)))
            assertEquals("string $s", s, pitch.felt?.string)
            assertEquals("string $s, cents", 0.0, cents(pitch.felt!!.hz, hz), 2.0)
        }
    }

    @Test fun `how fast the sensor goes is measured, not taken from what it says`() {
        for (rate in listOf(403.18, 416.7, 498.2)) {
            val pitch = MotionPitch(doubleBass)
            pitch.feed(FakeSensor(rate).readings(4.0, FakeSensor.Note(55.0)))
            assertEquals(rate, pitch.rate, 0.03)
            assertEquals("at $rate a second", 0.0, cents(pitch.felt!!.hz, 55.0), 2.0)
        }
    }

    @Test fun `nothing is sure of a string in a still phone's noise`() {
        val pitch = MotionPitch(doubleBass)
        var looks = 0
        var sure = 0
        pitch.feed(FakeSensor(seed = 5).readings(20.0)) { looks++; if (pitch.felt?.sure == true) sure++ }
        assertTrue("$looks looks", looks > 150)
        assertEquals(0, sure)
    }

    @Test fun `a new pluck leaves out the string before it`() {
        val pitch = MotionPitch(doubleBass)
        var first = Double.NaN
        pitch.feed(FakeSensor(seed = 3).readings(3.5, FakeSensor.Note(55.0, until = 2.0), FakeSensor.Note(73.8, from = 2.0, level = 0.6))) { t ->
            if (t > 2.0 && first.isNaN() && pitch.felt?.string == 2) first = t - 2.0
        }
        assertTrue("read after $first s", first < 0.7)
        assertEquals(0.0, cents(pitch.felt!!.hz, 73.8), 2.0)
    }

    @Test fun `it starts again after readings are missed`() {
        val pitch = MotionPitch(doubleBass)
        val readings = FakeSensor(seed = 4).readings(4.0, FakeSensor.Note(55.0))
        pitch.feed(readings.subList(0, 800))
        assertNotNull(pitch.felt)
        val after = readings[806]
        pitch.add(after.nanos, after.x, after.y, after.z)
        assertNull(pitch.felt)
        assertEquals(0.0, pitch.rate, 0.0)
        pitch.feed(readings.subList(807, readings.size))
        assertEquals(403.18, pitch.rate, 0.1)
        assertEquals(0.0, cents(pitch.felt!!.hz, 55.0), 2.0)
    }

    @Test fun `strings over half its rate are out of its reach`() {
        val pitch = MotionPitch(guitar)
        assertTrue(pitch.reaches(146.8))
        assertFalse(pitch.reaches(196.0))
        // A faster sensor reaches further.
        pitch.feed(FakeSensor(498.2).readings(1.0))
        assertTrue(pitch.reaches(196.0))
        assertFalse(pitch.reaches(246.9))
    }
}
