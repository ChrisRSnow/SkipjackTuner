package com.crsnow.skipjack.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.crsnow.skipjack.theory.MotionPitch
import com.crsnow.skipjack.theory.cents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import kotlin.math.abs

/** A phone's motion sensor: its accelerometer, if that's fast enough to feel a string. */
interface MotionInput {
    /** Which one it is, for a saved file's notes. */
    val description: String

    /** Starts it: each reading comes on the sensor's own thread, with its time (ns, by the clock of [now]) and the acceleration on each axis, m/s². */
    fun start(onReading: (nanos: Long, x: Float, y: Float, z: Float) -> Unit)
    fun stop()

    /** The time by the clock its readings are timed with, ns. */
    fun now(): Long
}

/** Provided on a phone whose motion sensor could feel a string. */
val LocalMotionInput = staticCompositionLocalOf<MotionInput?> { null }

/**
 * The motion sensor test's orchestration, apart from how it's drawn: the sensor ([MotionInput]) feeding a
 * [MotionPitch] for an instrument's [strings] (their pitches, Hz), set beside what the microphone reads ([heard]).
 * What comes of it is published in [view]; the readings behind it are kept, the last [keptSeconds] of them or a
 * little less, to be saved ([write]) and looked into.
 */
class MotionEngine(private val input: MotionInput, val strings: List<Double>, private val keptSeconds: Double = KEPT_SECONDS) {
    /**
     * How the sensor did on a string, going by the microphone: of the [looks] it took while the microphone was sure of
     * that string, how often it was sure of the same one ([felt]) and of another ([wrong]); and how far its pitch was
     * from the microphone's when it [felt] it, the middle one, in cents (+ sharper).
     */
    data class Result(val looks: Int, val felt: Int, val wrong: Int, val cents: Double?)

    /**
     * What the sensor feels now ([felt]), how far the strongest vibration stands over its noise, the readings it gives
     * a second, how many [seconds] of them are kept, and the [results] so far, one for each string.
     */
    data class View(
        val felt: MotionPitch.Felt? = null, val strengthDb: Double = 0.0, val rate: Double = 0.0, val seconds: Double = 0.0,
        val results: List<Result> = emptyList(),
    )

    private val _view = MutableStateFlow(View(results = strings.map { Result(0, 0, 0, null) }))
    val view: StateFlow<View> = _view.asStateFlow()

    private class Heard(val nanos: Long, val hz: Double, val sure: Boolean)
    private class Felt(val nanos: Long, val seconds: Double, val pitch: MotionPitch.Felt)
    private class Tally {
        var looks = 0
        var wrong = 0
        val cents = ArrayList<Double>()
        fun result() = Result(looks, cents.size, wrong, if (cents.isEmpty()) null else cents.sorted()[cents.size / 2])
    }

    // What's kept comes on the sensor's thread and the main one, and is saved from another.
    private val lock = Any()
    private var times = LongArray(8192)
    private var values = FloatArray(3 * 8192)
    private var count = 0
    private val heard = ArrayList<Heard>()
    private val felt = ArrayList<Felt>()
    private val tallies = strings.map { Tally() }
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        // A new one each time: what the last knew before a pause is no use after it.
        val pitch = MotionPitch(strings)
        input.start { nanos, x, y, z ->
            val new = pitch.add(nanos, x, y, z)
            synchronized(lock) {
                if (!running) return@synchronized
                keep(nanos, x, y, z)
                if (new) {
                    pitch.felt?.let { felt += Felt(nanos, pitch.seconds, it) }
                    compare(nanos, pitch)
                    publish(pitch.felt, pitch.strengthDb, pitch.rate)
                } else if (pitch.rate == 0.0) {
                    // Nothing measured: readings too far apart for it, most likely. This says how far.
                    if (count % SLOW_CHECK == 0) publish(null, 0.0, (SLOW_CHECK - 1) * 1e9 / (nanos - times[count - SLOW_CHECK]))
                } else if (count % MotionPitch.HOP == 0) {
                    // A pluck's too new to look at, or the phone's being handled: what's shown stands, and the clock goes on.
                    publish(_view.value.felt, _view.value.strengthDb, pitch.rate)
                }
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        input.stop()
        synchronized(lock) { publish(null, 0.0, _view.value.rate) }
    }

    /** What the microphone reads now: [hz], or null for nothing, and whether it's settled. */
    fun heard(hz: Double?, sure: Boolean) {
        if (hz == null || !running) return
        val nanos = input.now() - MICROPHONE_BEHIND
        synchronized(lock) { heard += Heard(nanos, hz, sure) }
    }

    private fun publish(felt: MotionPitch.Felt?, strengthDb: Double, rate: Double) {
        _view.value = View(felt, strengthDb, rate, seconds(), tallies.map(Tally::result))
    }

    private fun seconds() = if (count < 2) 0.0 else (times[count - 1] - times[0]) / 1e9

    private fun keep(nanos: Long, x: Float, y: Float, z: Float) {
        if (count == times.size) {
            if (seconds() < keptSeconds) {
                times = times.copyOf(2 * count)
                values = values.copyOf(6 * count)
            } else {
                // The oldest quarter goes.
                val gone = count / 4
                times.copyInto(times, 0, gone, count)
                values.copyInto(values, 0, 3 * gone, 3 * count)
                count -= gone
                heard.removeAll { it.nanos < times[0] }
                felt.removeAll { it.nanos < times[0] }
            }
        }
        times[count] = nanos
        values[3 * count] = x
        values[3 * count + 1] = y
        values[3 * count + 2] = z
        count++
    }

    /**
     * Sets a look by the sensor beside what the microphone was sure of in the middle half of the same stretch, if
     * that was one of the strings the sensor can tell.
     */
    private fun compare(nanos: Long, pitch: MotionPitch) {
        val quarter = (pitch.seconds / 4 * 1e9).toLong()
        val same = ArrayList<Double>()
        for (h in heard.asReversed()) {
            if (h.nanos < nanos - 3 * quarter) break
            if (h.nanos <= nanos - quarter && h.sure) same += h.hz
        }
        if (same.size < FEWEST) return
        val hz = same.sorted()[same.size / 2]
        val string = strings.indices.minBy { abs(cents(hz, strings[it])) }
        if (abs(cents(hz, strings[string])) > SAME_STRING_CENTS || !pitch.reaches(strings[string])) return
        val tally = tallies[string]
        tally.looks++
        val now = pitch.felt?.takeIf { it.sure } ?: return
        if (now.string == string) tally.cents += cents(now.hz, hz) else tally.wrong++
    }

    /**
     * Writes what's kept to [file] as text, a thing a line with tabs between: [notes] first, each after a #; then what
     * the sensor felt (S), what the microphone read (M), and the sensor's own readings (A), as the notes there explain.
     */
    fun write(file: File, notes: List<String>) {
        fun Double.text(places: Int) = String.format(Locale.ROOT, "%.${places}f", this)
        // Copied first, so the sensor isn't kept waiting.
        val now: View
        val times: LongArray
        val values: FloatArray
        val heard: List<Heard>
        val felt: List<Felt>
        synchronized(lock) {
            now = _view.value
            times = this.times.copyOf(count)
            values = this.values.copyOf(3 * count)
            heard = this.heard.toList()
            felt = this.felt.toList()
        }
        file.bufferedWriter().use { out ->
            fun line(vararg parts: Any) {
                for (i in parts.indices) {
                    if (i > 0) out.write("\t")
                    out.write(parts[i].toString())
                }
                out.write("\n")
            }
            for (n in notes) line("# $n")
            line("# sensor: ${input.description}; ${now.rate.text(3)} readings a second")
            for ((i, r) in now.results.withIndex()) {
                val cents = r.cents?.let { "${it.text(2)} cents from the microphone's" } ?: "none"
                line("# string ${strings[i].text(3)} Hz: ${r.looks} looks, ${r.felt} the same as the microphone, ${r.wrong} another string; its pitch $cents")
            }
            line("# S: what the sensor felt: time (ns), Hz, over the last (s), partials, strength (dB), sure (1 or 0)")
            line("# M: what the microphone read: time (ns, about when it sounded), Hz, sure (1 or 0)")
            line("# A: the sensor's readings: time (ns), x, y, z (m/s2)")
            for (f in felt) line("S", f.nanos, f.pitch.hz.text(4), f.seconds.text(2), f.pitch.partials, f.pitch.strengthDb.text(1), if (f.pitch.sure) 1 else 0)
            for (h in heard) line("M", h.nanos, h.hz.text(4), if (h.sure) 1 else 0)
            for (i in times.indices) line("A", times[i], values[3 * i], values[3 * i + 1], values[3 * i + 2])
        }
    }

    companion object {
        /** Readings are kept for five minutes or so: two and a half megabytes, six as text. */
        const val KEPT_SECONDS = 300.0
        /** How long after a sound the tuner's reading of it comes, ns: half its frame, half its last five readings, and the microphone's own delay. */
        const val MICROPHONE_BEHIND = 200_000_000L
        /** The microphone's readings it takes to compare with. */
        const val FEWEST = 3
        const val SAME_STRING_CENTS = 100.0
        /** Readings the rate is worked out over when they come too slowly to be used; fewer a second than [TOO_SLOW] are. */
        const val SLOW_CHECK = 100
        const val TOO_SLOW = 350.0
    }
}
