package com.crsnow.skipjack.ui

import com.crsnow.skipjack.theory.PitchMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class TunerEngineTest {
    /** A microphone that plays half a second of a quiet room, then a string plucked at [hz], in the blocks a phone gives. */
    private class FakeInput(private val hz: Double, private val seconds: Double = 1.7) : AudioInput {
        var started = 0
        var stopped = 0
        override fun start(sampleRate: Int, onBlock: (FloatArray, Int) -> Unit, onError: (String) -> Unit) {
            started++
            val random = Random(3)
            val block = FloatArray(1024)
            val onset = sampleRate / 2
            var t = 0
            repeat((seconds * sampleRate / block.size).toInt()) {
                for (i in block.indices) {
                    val n = t + i
                    var x = 3e-4 * (random.nextDouble() - 0.5)
                    if (n >= onset) {
                        val s = (n - onset).toDouble() / sampleRate
                        for (h in 1..6) x += 0.2 / h * exp(-s / 1.5) * sin(2 * PI * h * hz * s)
                    }
                    block[i] = x.toFloat()
                }
                t += block.size
                onBlock(block, block.size)
            }
        }

        override fun stop() {
            stopped++
        }
    }

    private class MapStore : SettingsStore {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
    }

    @Test fun `the engine reads what the microphone hears and clears it on stop`() {
        val input = FakeInput(110.0)
        val engine = TunerEngine(input)
        engine.start(82.4, "Guitar")
        val hz = engine.hz.value
        assertNotNull(hz)
        assertTrue("heard $hz", abs(1200 * ln(hz!! / 110.0) / ln(2.0)) < 1)
        assertNotNull(engine.loudest.value)
        engine.stop()
        assertNull(engine.hz.value)
        assertFalse(engine.sure.value)
        assertEquals(1, input.stopped)
        // Stopping again does nothing more.
        engine.stop()
        assertEquals(1, input.stopped)
    }

    @Test fun `the engine aims the strobe where it's told`() {
        val engine = TunerEngine(FakeInput(110.0))
        engine.aimHz = 110.0
        engine.start(82.4, "Guitar")
        val view = engine.strobe
        assertNotNull(view)
        assertEquals(110.0, view!!.targetHz, 1e-9)
        engine.stop()
        assertNull(engine.strobe)
    }

    @Test fun `concert pitch is taken from a note on another instrument`() {
        // The E above middle C on a piano whose A is at 438.6 Hz.
        val engine = TunerEngine(FakeInput(438.6 * 2.0.pow(-5 / 12.0), seconds = 2.5))
        engine.match(440.0)
        engine.start(82.4, "Guitar")
        val match = engine.matched.value
        assertNotNull(match)
        assertEquals("E4", match!!.note)
        assertEquals(438.6, match.a4, 0.05)
        engine.stop()
        // Given up, it says nothing; and the last answer goes.
        engine.match(440.0)
        assertNull(engine.matched.value)
        engine.cancelMatch()
        engine.start(82.4, "Guitar")
        assertNull(engine.matched.value)
        engine.stop()
    }

    @Test fun `what a note did to concert pitch is said only while it stands`() {
        fun hz(hz: Double) = "%.1f Hz".format(hz)
        val heard = PitchMatch.Match(69, 441.32, 441.32)
        assertEquals("Set from A4 at ${hz(441.3)}.", matchSaid(heard, 441.3))
        // Set by hand since.
        assertNull(matchSaid(heard, 440.0))
        assertNull(matchSaid(heard, 441.4))
        // An A lower than it goes, heard with it already at its lowest.
        assertEquals("That makes A4 ${hz(412.0)}, but this only goes from 415 to 466.", matchSaid(PitchMatch.Match(69, 412.0, 412.0), 415.0))
    }

    @Test fun `without a microphone the engine starts quietly`() {
        val engine = TunerEngine(null)
        assertFalse(engine.canListen)
        engine.start(82.4, "Guitar")
        assertNull(engine.hz.value)
        engine.stop()
    }

    @Test fun `settings keep their defaults, ranges and earlier values`() {
        val store = MapStore()
        val repo = TunerSettingsRepository(store)
        assertEquals(440.0, repo.referenceA, 0.0)
        assertEquals(TUNER_THRESHOLD_DB, repo.thresholdDb)
        assertEquals(TUNER_IGNORE_ROOM_TONES, repo.ignoreRoomTones)
        assertNull(repo.tuningName)
        repo.referenceA = 1000.0
        assertEquals(MAX_REFERENCE_A, repo.referenceA, 0.0)
        // Values an earlier version saved as numbers or flags come back as text.
        store.map["thresholdDb"] = "22"
        store.map["ignoreRoomTones"] = "false"
        assertEquals(22, repo.thresholdDb)
        assertFalse(repo.ignoreRoomTones)
        for (bad in listOf("not a number", "NaN")) {
            store.map["referenceA"] = bad
            assertEquals(440.0, repo.referenceA, 0.0)
        }
    }

    @Test fun `concert pitch is kept to a tenth of a hertz, a whole number as earlier versions wrote it`() {
        val store = MapStore()
        val repo = TunerSettingsRepository(store)
        repo.referenceA = 438.5999999
        assertEquals("438.6", store.map["referenceA"])
        assertEquals(438.6, repo.referenceA, 0.0)
        repo.referenceA = 442.0
        assertEquals("442", store.map["referenceA"])
        store.map["referenceA"] = "415"
        assertEquals(415.0, repo.referenceA, 0.0)
    }

    @Test fun `tuning offsets are kept per instrument type`() {
        val repo = TunerSettingsRepository(MapStore())
        repo.setSweetening("Guitar", listOf(-2.3, -2.1, 0.0, -0.4))
        assertEquals(listOf(-2.3, -2.1, 0.0, -0.4), repo.sweetening("Guitar"))
        assertEquals(emptyList<Double>(), repo.sweetening("Bass"))
        repo.setSweetening("Guitar", listOf(99.0))
        assertEquals(listOf(MAX_SWEETEN_CENTS), repo.sweetening("Guitar"))
        repo.setSweetening("Guitar", emptyList())
        assertEquals(emptyList<Double>(), repo.sweetening("Guitar"))
    }

    @Test fun `the view model saves what changes and reloads it`() {
        val store = MapStore()
        val vm = TunerViewModel(TunerSettingsRepository(store))
        val bass = com.crsnow.skipjack.theory.Instruments.groups.first { it.name == "Bass" }.tunings.first()
        vm.setTuning(bass)
        vm.setReferenceA(441.7)
        vm.setSweeten(listOf(-1.0))
        val again = TunerViewModel(TunerSettingsRepository(store)).settings.value
        assertEquals(bass, again.tuning)
        assertEquals(441.7, again.referenceA, 0.0)
        assertEquals(listOf(-1.0), again.sweeten)
    }

    @Test fun `offset presets are saved, put in use and deleted per instrument type`() {
        val store = MapStore()
        val vm = TunerViewModel(TunerSettingsRepository(store))
        val guitar = com.crsnow.skipjack.theory.Instruments.groups.first { it.name == "Guitar" }.tunings.first()
        val bass = com.crsnow.skipjack.theory.Instruments.groups.first { it.name == "Bass" }.tunings.first()
        vm.setTuning(guitar)
        vm.setSweeten(listOf(-2.0, -1.5, 0.0))
        vm.savePreset("  Open\tchords\n ")
        vm.setSweeten(listOf(1.0))
        vm.savePreset("Bright, high")
        vm.savePreset("   ")
        assertEquals(listOf("Open chords", "Bright, high"), vm.settings.value.presets.map { it.name })
        assertEquals(listOf(-2.0, -1.5), vm.settings.value.presets[0].cents)
        vm.applyPreset(vm.settings.value.presets[0])
        assertEquals(listOf(-2.0, -1.5), vm.settings.value.sweeten)
        assertTrue(vm.settings.value.presets[0].matches(listOf(-2.0, -1.5, 0.0)))
        // The same name replaces, in its place at the end.
        vm.savePreset("Open chords")
        assertEquals(listOf("Bright, high", "Open chords"), vm.settings.value.presets.map { it.name })
        // Another instrument type has its own.
        vm.setTuning(bass)
        assertEquals(emptyList<SweetenPreset>(), vm.settings.value.presets)
        vm.setTuning(guitar)
        vm.deletePreset("Bright, high")
        val again = TunerViewModel(TunerSettingsRepository(store)).settings.value
        assertEquals(listOf(SweetenPreset("Open chords", listOf(-2.0, -1.5))), again.presets)
        // A damaged line is skipped, the rest kept.
        store.map["sweetenPresets.Guitar"] = "Good\t-1.0,2.0\nno tab here\nBad\t1.0,x\nEmpty\t"
        assertEquals(
            listOf(SweetenPreset("Good", listOf(-1.0, 2.0)), SweetenPreset("Empty", emptyList())),
            TunerSettingsRepository(store).sweetenPresets("Guitar"),
        )
    }

    @Test fun `a microphone response file is loaded, kept and removed`() {
        val store = MapStore()
        val vm = TunerViewModel(TunerSettingsRepository(store))
        assertNull(vm.loadMicResponse("notes.txt", "nothing to read here"))
        assertNull(vm.settings.value.micResponse)
        assertEquals(3, vm.loadMicResponse("umik.txt", "\"Sens Factor =-1.2dB\"\n20 -6\n1000 0\n10000 2.5\n"))
        val again = TunerViewModel(TunerSettingsRepository(store)).settings.value.micResponse
        assertEquals("umik.txt", again?.first)
        assertEquals(6.0, again!!.second.correctionDb(20.0), 1e-9)
        vm.removeMicResponse()
        assertNull(TunerViewModel(TunerSettingsRepository(store)).settings.value.micResponse)
    }

    @Test fun `the engine passes the microphone response to a running tracker`() {
        val engine = TunerEngine(FakeInput(110.0))
        val response = com.crsnow.skipjack.theory.MicResponse.parse("50 -10\n1000 0")
        engine.start(82.0, "Guitar")
        engine.micResponse = response
        assertEquals(response, engine.micResponse)
        engine.stop()
    }
}
