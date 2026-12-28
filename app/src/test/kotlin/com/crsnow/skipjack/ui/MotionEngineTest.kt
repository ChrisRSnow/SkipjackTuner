package com.crsnow.skipjack.ui

import com.crsnow.skipjack.theory.FakeSensor
import com.crsnow.skipjack.theory.FakeSensor.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

class MotionEngineTest {
    private val strings = listOf(41.203, 55.0, 73.416, 97.999)

    /** A sensor whose readings the test hands on itself, its clock at the latest one. */
    private class HandInput : MotionInput {
        override val description = "a made-up phone"
        var onReading: ((Long, Float, Float, Float) -> Unit)? = null
        var stopped = 0
        private var clock = 0L
        override fun start(onReading: (nanos: Long, x: Float, y: Float, z: Float) -> Unit) {
            this.onReading = onReading
        }

        override fun stop() {
            stopped++
            onReading = null
        }

        override fun now() = clock

        /** Gives the engine [readings], telling it 20 times a second what the microphone reads: [heard] at so many seconds. */
        fun play(engine: MotionEngine, readings: List<FakeSensor.Reading>, heard: (Double) -> Double?) {
            for ((i, r) in readings.withIndex()) {
                clock = r.nanos
                if (i % 20 == 0) heard((r.nanos - FakeSensor.START) / 1e9).let { engine.heard(it, it != null) }
                onReading!!(r.nanos, r.x, r.y, r.z)
            }
        }
    }

    @Test fun `each string is set beside what the microphone hears`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings)
        engine.start()
        // The A by the sensor is 3 cents sharp of what the microphone says.
        input.play(engine, FakeSensor().readings(4.0, Note(55.0 * 2.0.pow(3 / 1200.0)))) { if (it > 0.7) 55.0 else null }
        val view = engine.view.value
        assertNotNull(view.felt)
        assertEquals(403.2, view.rate, 0.1)
        assertEquals(4.0, view.seconds, 0.1)
        val a = view.results[1]
        assertTrue("$a", a.looks > 20 && a.felt >= a.looks - 2 && a.wrong == 0)
        assertEquals(3.0, a.cents!!, 1.0)
        for (s in listOf(0, 2, 3)) assertEquals(MotionEngine.Result(0, 0, 0, null), view.results[s])
    }

    @Test fun `another string than the microphone's counts as wrong`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings)
        engine.start()
        input.play(engine, FakeSensor().readings(3.0, Note(73.416))) { if (it > 0.7) 41.2 else null }
        val e = engine.view.value.results[0]
        assertTrue("$e", e.looks > 10 && e.felt == 0 && e.wrong > 10)
        assertNull(e.cents)
        // Nor does it count towards the string it took it for.
        assertEquals(0, engine.view.value.results[2].looks)
    }

    @Test fun `a string too high for the sensor isn't counted, nor a note near none`() {
        val input = HandInput()
        val engine = MotionEngine(input, listOf(146.832, 195.998, 246.942))
        engine.start()
        input.play(engine, FakeSensor().readings(3.0, Note(195.998))) { if (it > 0.7) 196.0 else null }
        input.play(engine, FakeSensor(seed = 2).readings(6.0, Note(165.0, from = 3.0)).filter { it.nanos > FakeSensor.START + 3_000_000_000 }) { 165.0 }
        for (r in engine.view.value.results) assertEquals(0, r.looks)
    }

    @Test fun `a sensor held back is said to be too slow`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings)
        engine.start()
        input.play(engine, FakeSensor(200.0).readings(3.0, Note(55.0))) { 55.0 }
        val view = engine.view.value
        assertEquals(200.0, view.rate, 1.0)
        assertTrue(view.rate < MotionEngine.TOO_SLOW)
        assertNull(view.felt)
    }

    @Test fun `the clock goes on while the phone's being handled`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings)
        engine.start()
        // A knock every fifth of a second: always too soon after the last to look for a string.
        val knocks = Array(25) { Note(35.0 + it, from = 0.5 + 0.2 * it, level = 2.0, until = 0.55 + 0.2 * it) }
        input.play(engine, FakeSensor().readings(5.0, *knocks)) { null }
        assertEquals(5.0, engine.view.value.seconds, 0.15)
        assertTrue(engine.view.value.results.all { it.looks == 0 })
    }

    @Test fun `stopping clears what's felt but keeps the results`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings)
        engine.start()
        engine.start()
        input.play(engine, FakeSensor().readings(3.0, Note(55.0))) { if (it > 0.7) 55.0 else null }
        engine.stop()
        engine.stop()
        assertEquals(1, input.stopped)
        assertNull(engine.view.value.felt)
        assertTrue(engine.view.value.results[1].felt > 10)
        // What the microphone hears while it's stopped is let go.
        engine.heard(55.0, true)
        // And started again it carries on adding to them.
        val before = engine.view.value.results[1].felt
        engine.start()
        input.play(engine, FakeSensor(seed = 9).readings(9.0, Note(55.0, from = 6.0)).filter { it.nanos > FakeSensor.START + 5_000_000_000 }) { if (it > 6.2) 55.0 else null }
        assertTrue(engine.view.value.results[1].felt > before + 10)
    }

    @Test fun `what's kept is written out, the last of it once there's too much`() {
        val input = HandInput()
        val engine = MotionEngine(input, strings, keptSeconds = 10.0)
        engine.start()
        val readings = FakeSensor().readings(24.0, *Array(5) { Note(55.0, from = 0.5 + 4 * it, until = 4.5 + 4 * it) })
        input.play(engine, readings) { if (it > 0.7) 55.01 else null }
        val file = File.createTempFile("motion", ".txt")
        try {
            engine.write(file, listOf("a note", "and another"))
            val lines = file.readLines()
            assertEquals(listOf("# a note", "# and another"), lines.take(2))
            assertTrue(lines[2], lines[2].startsWith("# sensor: a made-up phone; 403.1"))
            val kinds = lines.filter { !it.startsWith("#") }.groupBy { it.substringBefore('\t') }
            assertEquals(setOf("S", "M", "A"), kinds.keys)
            val sensor = kinds.getValue("A").map { it.split("\t") }
            // Ten seconds at the least, and no more than the store it began with holds; the latest ones, in order.
            assertTrue("${sensor.size} readings", sensor.size in 4032..8192)
            assertEquals(readings.takeLast(sensor.size).map { it.nanos }, sensor.map { it[1].toLong() })
            assertEquals(readings.last().z, sensor.last()[4].toFloat(), 0f)
            val since = sensor.first()[1].toLong()
            for (kind in listOf("S", "M")) assertTrue(kinds.getValue(kind).all { it.split("\t")[1].toLong() >= since })
            val felt = kinds.getValue("S").last().split("\t")
            assertEquals(55.0, felt[2].toDouble(), 0.1)
            assertEquals(7, felt.size)
        } finally {
            file.delete()
        }
    }
}
