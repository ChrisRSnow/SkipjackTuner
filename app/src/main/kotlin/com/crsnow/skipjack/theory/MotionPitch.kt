package com.crsnow.skipjack.theory

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A string's pitch felt rather than heard: from a phone's motion sensor (its accelerometer), the phone held against
 * the instrument. Its readings go in as the sensor gives them ([add]), and about ten times a second it looks through
 * the last second of them for one of [strings], their pitches in Hz.
 *
 * The sensor gives some 400 readings a second, which can follow nothing over 200 Hz: of a double bass' strings, the
 * lowest one to four partials. A partial over that isn't lost, though. It shows folded down, a 330 Hz E at 403
 * readings a second as 73 Hz, and where each one lands can be worked out: the rate is measured from the readings'
 * own times (the sensor says 400 and gives 403), and the string is known to be near one of [strings]. So a pitch near
 * each string is tried, with the string more or less stiff, and the one that best explains the peaks heard is taken;
 * then those partials are fitted. The lowest partials count for less in that: near one of the body's own resonances
 * they're pulled, a double bass' lowest by up to 30 cents.
 *
 * On recorded notes put through a model of the sensor, with the noise measured from a phone's, it read a bass guitar's
 * strings within 5 cents 19 times in 20, a guitar's lower three nearly as often, and a double bass' two times in three.
 * How strongly a phone feels a real one is what the motion sensor test is for.
 *
 * Tuning by a phone's accelerometer is an idea from the phone-sensors project (github.com/tautme), written afresh.
 */
class MotionPitch(private val strings: List<Double>) {
    /**
     * A pitch felt: [hz], near [string] (its place in [strings]), from [partials] of them, the strongest [strengthDb]
     * over the sensor's noise; and whether it's [sure], the one before having said the same.
     */
    class Felt(val hz: Double, val string: Int, val partials: Int, val strengthDb: Double, val sure: Boolean)

    /** The latest pitch felt; null while there's none. */
    var felt: Felt? = null
        private set

    /** Readings a second, as their times say; 0 before there are enough. */
    var rate = 0.0
        private set

    /** How far the strongest vibration of the last second stands over the sensor's noise, dB. */
    var strengthDb = 0.0
        private set

    /** How long a stretch was looked through for [felt], up to now, in seconds: since the last pluck, a second at the most. */
    var seconds = 0.0
        private set

    private val times = LongArray(TIMED)
    private val axes = Array(3) { DoubleArray(WINDOW) }
    private val filters = Array(3) { Rumble() }
    private var count = 0L
    /** The reading the latest pluck began at, and the vibration's power in the block under way and the two before it. */
    private var pluckedAt = 0L
    private var block = 0.0
    private var before = 0.0
    private var beforeThat = 0.0

    private val power = DoubleArray(SIZE / 2 + 1)
    private val floor = DoubleArray(SIZE / 2 + 1)

    /** Takes a reading: its time [nanos], and the acceleration on each axis, in m/s². Returns whether [felt] and the rest are new. */
    fun add(nanos: Long, x: Float, y: Float, z: Float): Boolean {
        if (count > 0) {
            val since = nanos - times[((count - 1) % TIMED).toInt()]
            if (since <= 0) return false
            // Readings missed: what's after can't be put with what's before.
            if (since > 1.6e9 / (if (rate > 0) rate else SLOWEST)) restart()
        }
        val at = (count % WINDOW).toInt()
        val v0 = filters[0](x)
        val v1 = filters[1](y)
        val v2 = filters[2](z)
        axes[0][at] = v0
        axes[1][at] = v1
        axes[2][at] = v2
        times[(count % TIMED).toInt()] = nanos
        count++
        block += v0 * v0 + v1 * v1 + v2 * v2
        if (count % BLOCK == 0L) {
            // A pluck: louder at once. What was sounding before it is left out from here.
            if (count > 3 * BLOCK && block > PLUCK * maxOf(before, beforeThat)) pluckedAt = count - BLOCK
            beforeThat = before
            before = block
            block = 0.0
        }
        if (count % HOP != 0L) return false
        measureRate()
        val from = maxOf(pluckedAt + ATTACK, count - WINDOW, SETTLING.toLong())
        if (count - from < SHORTEST) return false
        val last = felt
        val next = look((count - from).toInt())
        seconds = (count - from) / rate
        felt = next?.let { Felt(it.hz, it.string, it.partials, it.strengthDb, last != null && abs(cents(it.hz, last.hz)) < AGREE_CENTS) }
        return true
    }

    private fun restart() {
        count = 0
        rate = 0.0
        pluckedAt = 0
        block = 0.0
        before = 0.0
        beforeThat = 0.0
        felt = null
        for (f in filters) f.clear()
    }

    /** [rate], from a straight line through the last few seconds' times. */
    private fun measureRate() {
        val n = minOf(count, TIMED.toLong()).toInt()
        val first = count - n
        val start = times[(first % TIMED).toInt()]
        val middle = (n - 1) / 2.0
        var up = 0.0
        var across = 0.0
        for (i in 0 until n) {
            val t = (times[((first + i) % TIMED).toInt()] - start).toDouble()
            up += (i - middle) * t
            across += (i - middle) * (i - middle)
        }
        rate = 1e9 * across / up
    }

    /** Where [hz] shows at [rate] readings a second. */
    private fun folded(hz: Double): Double = (hz % rate).let { if (it > rate / 2) rate - it else it }

    /** The power over the last [n] readings at [SIZE]`/2 + 1` frequencies up to half the rate, on all three axes together, and the noise under it. */
    private fun transform(n: Int) {
        power.fill(0.0)
        for (axis in axes) {
            val re = DoubleArray(SIZE)
            val im = DoubleArray(SIZE)
            for (i in 0 until n) re[i] = axis[((count - n + i) % WINDOW).toInt()] * (0.5 - 0.5 * cos(2 * PI * (i + 0.5) / n))
            fft(re, im)
            for (k in power.indices) power[k] += re[k] * re[k] + im[k] * im[k]
        }
        // What the filter took off the lowest of it, put back: the noise is level again.
        val lowest = (LOWEST_HZ * SIZE / rate).toInt()
        val highest = (HIGHEST * SIZE).toInt()
        for (k in lowest..highest) power[k] *= (1 + (RUMBLE_BEND / tan(PI * k / SIZE)).pow(4)).pow(2)
        // The noise: the lower quarter of what's around, a few partials among it, brought to the noise's mean.
        val reach = (FLOOR_HZ * SIZE / rate).toInt()
        var k = lowest
        while (k <= highest) {
            val from = maxOf(lowest, k - reach)
            val around = DoubleArray((minOf(highest, k + reach) - from) / 8 + 1) { power[from + 8 * it] }
            around.sort()
            val here = around[around.size / 4] / LOWER_QUARTER + 1e-12
            for (j in k..minOf(k + 31, highest)) floor[j] = here
            k += 32
        }
    }

    private class Found(val hz: Double, val string: Int, val partials: Int, val strengthDb: Double)

    private fun look(n: Int): Found? {
        transform(n)
        val perHz = SIZE / rate
        val lowest = (LOWEST_HZ * perHz).toInt()
        val highest = (HIGHEST * SIZE).toInt()
        // The peaks, strongest first, none beside a stronger one; and at each frequency near one, which it is.
        val peaks = (lowest..highest).filter { power[it] > PEAK * floor[it] && power[it] >= power[it - 1] && power[it] > power[it + 1] }
            .sortedByDescending { power[it] / floor[it] }
            .fold(ArrayList<Int>()) { kept, k -> if (kept.size < MOST_PEAKS && kept.none { abs(it - k) < APART_HZ * perHz }) kept += k; kept }
        strengthDb = peaks.firstOrNull()?.let { 10 * log10(power[it] / floor[it]) } ?: 0.0
        if (peaks.isEmpty()) return null
        val near = (NEAR_HZ * perHz).roundToInt()
        val whose = IntArray(power.size) { -1 }
        for (p in peaks.indices.reversed()) for (k in maxOf(0, peaks[p] - near)..minOf(power.size - 1, peaks[p] + near)) whose[k] = p
        // Levels against the strongest peak's, dB; a partial with no peak is no louder than the noise.
        val top = power[peaks.first()]
        val level = DoubleArray(peaks.size) { 10 * log10(power[peaks[it]] / top) }
        val left = DoubleArray(peaks.size) { maxOf(0.0, (level[it] + STRAY_DB) / STRAY_SLOPE) }

        var best = Double.POSITIVE_INFINITY
        var bestHz = 0.0
        var bestStiff = 0.0
        var bestString = 0
        val explained = BooleanArray(peaks.size)
        for (s in strings.indices) if (reaches(strings[s])) for (step in -REACH_CENTS / STEP_CENTS..REACH_CENTS / STEP_CENTS) {
            val first = strings[s] * 2.0.pow(step * STEP_CENTS / 1200.0)
            for (stiff in STIFFNESS) {
                explained.fill(false)
                var cost = 0.0
                for (h in 1..PARTIALS) {
                    val hz = partial(first, stiff, h)
                    if (hz > LIMIT_HZ) break
                    val k = (folded(hz) * perHz).roundToInt()
                    if (k !in lowest..highest) continue
                    val p = whose[k]
                    if (p >= 0) explained[p] = true
                    if (h <= EXPECTED) {
                        val here = if (p >= 0) level[p] else 10 * log10(floor[k] * PEAK / top)
                        val short = -FADE_DB * (h - 1) + passed(hz) - here
                        if (short > 0) cost += (short / SPREAD_DB).let { it * it / 2 }
                    }
                }
                for (p in left.indices) if (!explained[p]) cost += left[p]
                if (cost < best) {
                    best = cost
                    bestHz = first
                    bestStiff = stiff
                    bestString = s
                }
            }
        }
        return if (best < Double.POSITIVE_INFINITY) fit(bestHz, bestStiff, bestString, n) else null
    }

    /**
     * Whether a string at [hz] can be told by this sensor, being under half its rate. One over that would show too,
     * but just as one as far under it does: at 403 readings a second, a guitar's B a little sharp is its D.
     */
    fun reaches(hz: Double) = hz < HIGHEST * (if (rate > 0) rate else SLOWEST)

    /** How much of [hz] the sensor passes, dB: it averages four readings of its own, taken at four times the rate. */
    private fun passed(hz: Double): Double {
        val x = PI * hz / (4 * rate)
        return 20 * log10(abs(sin(4 * x) / (4 * sin(x))) + 1e-2)
    }

    /** The [h]th partial of a string whose first is at [first], stiff by [stiff]. */
    private fun partial(first: Double, stiff: Double, h: Int) = h * first * sqrt((1 + stiff * h * h) / (1 + stiff))

    /** The pitch that best fits where the partials of a string about [first] Hz are, its stiffness with it; the odd one out counts for less. */
    private fun fit(first: Double, stiff: Double, string: Int, n: Int): Found? {
        val perHz = SIZE / rate
        val seconds = n / rate
        val off = ArrayList<Double>()
        val error = ArrayList<Double>()
        val bend = ArrayList<Double>()
        var loudest = 0.0
        for (h in 1..PARTIALS) {
            val hz = partial(first, stiff, h)
            if (hz > LIMIT_HZ) break
            val at = folded(hz)
            val middle = (at * perHz).roundToInt()
            val reach = (FIT_HZ * perHz).toInt()
            if (middle - reach < LOWEST_HZ * perHz || middle + reach > HIGHEST * SIZE) continue
            val k = (middle - reach..middle + reach).maxBy { power[it] }
            val db = 10 * log10(power[k] / floor[k])
            if (db < FIT_DB || power[k] <= power[k - 1] || power[k] <= power[k + 1]) continue
            // The peak's own frequency, by a parabola through it and its neighbours.
            val a = ln(power[k - 1])
            val b = ln(power[k])
            val c = ln(power[k + 1])
            val there = (k + 0.5 * (a - c) / (a - 2 * b + c)) / perHz
            val way = if (hz % rate > rate / 2) -1 else 1
            loudest = maxOf(loudest, db)
            off += way * (there - at) / hz * CENTS_PER_RATIO
            error += hypot(0.8 / seconds / hz * CENTS_PER_RATIO * 10.0.pow(-db / 20) + 0.3, PULLED.getOrElse(h - 1) { PULLED.last() })
            bend += CENTS_PER_RATIO / 2 * (h * h - 1) * 1e-4
        }
        if (off.isEmpty()) return null
        var shift = 0.0
        var stiffer = 0.0
        val trust = DoubleArray(off.size) { 1.0 }
        repeat(8) {
            var a = 0.0; var b = 0.0; var c = 1.0
            var d = 0.0; var e = TYPICAL_STIFFNESS - stiff * 1e4
            for (i in off.indices) {
                val w = trust[i] / (error[i] * error[i])
                a += w; b += w * bend[i]; c += w * bend[i] * bend[i]
                d += w * off[i]; e += w * bend[i] * off[i]
            }
            val det = a * c - b * b
            shift = (d * c - b * e) / det
            stiffer = (a * e - b * d) / det
            for (i in off.indices) trust[i] = 1 / maxOf(1.0, abs(off[i] - shift - stiffer * bend[i]) / error[i] / 1.5)
        }
        return Found(first * 2.0.pow(shift / 1200), string, off.size, loudest)
    }

    /** Takes out gravity and the hand's own shaking, which are slower than any string. */
    private class Rumble {
        private var first = Float.NaN
        private var stages = make()
        private fun make() = List(2) { Biquad.highPass(RUMBLE_HZ, SLOWEST.toInt()) }
        operator fun invoke(v: Float): Double {
            if (first.isNaN()) first = v
            return stages.fold(v - first) { x, stage -> stage(x) }.toDouble()
        }

        fun clear() {
            first = Float.NaN
            stages = make()
        }
    }

    companion object {
        /** Readings a second at the least for this to be worth trying; a phone's sensor gives about this many. */
        const val SLOWEST = 400.0
        /** A second of readings, looked through every tenth of one; at least 0.4 s of them. */
        const val WINDOW = 400
        const val HOP = 40
        const val SHORTEST = 160
        /** Readings the filters take to settle, and a pluck's attack to pass. */
        const val SETTLING = 120
        const val ATTACK = 20
        /** Readings the rate is measured over, about 5 s. */
        const val TIMED = 2048
        /** A pluck is this many times the power of the last two blocks of this many readings. */
        const val BLOCK = 20
        const val PLUCK = 6.0
        const val RUMBLE_HZ = 24.0
        /** The filter's corner, as its response works out from it: it's made for [SLOWEST] readings a second, and goes as the real rate does. */
        private val RUMBLE_BEND = tan(PI * RUMBLE_HZ / SLOWEST)
        const val SIZE = 4096
        /** The lowest frequency looked at, and the highest as a share of the rate. */
        const val LOWEST_HZ = 28.0
        const val HIGHEST = 0.48
        const val FLOOR_HZ = 24.0
        /** Noise's lower quarter as a share of its mean, on three axes (a chi-squared with 6 degrees of freedom). */
        const val LOWER_QUARTER = 0.575
        /** A peak is this many times the noise's power; at most this many are looked at, none closer than this. */
        const val PEAK = 12.0
        const val MOST_PEAKS = 16
        const val APART_HZ = 1.6
        /** How near a partial's place a peak must be to be it. */
        const val NEAR_HZ = 0.6
        /** How far from a string's pitch is looked, cents, in what steps. */
        const val REACH_CENTS = 100
        const val STEP_CENTS = 2
        val STIFFNESS = doubleArrayOf(0.2e-4, 1e-4, 2e-4, 3.5e-4, 6e-4)
        const val TYPICAL_STIFFNESS = 1.0
        const val PARTIALS = 12
        /** Partials over this aren't looked for: the sensor's own averaging leaves little of them. */
        const val LIMIT_HZ = 1000.0
        /**
         * A string's partials up to this one should be there, each about this much under the one below, give or take
         * this: how far short one falls counts against a pitch, squared.
         */
        const val EXPECTED = 6
        const val FADE_DB = 3.0
        const val SPREAD_DB = 12.0
        /** A peak the pitch doesn't explain counts against it by its level: nothing this far under the strongest, and one for each step up. */
        const val STRAY_DB = 35.0
        const val STRAY_SLOPE = 8.0
        const val FIT_HZ = 1.5
        const val FIT_DB = 13.0
        /** How far, in cents, the body may pull each partial from its place: the first, the second, and the rest. */
        val PULLED = doubleArrayOf(8.0, 4.0, 2.5)
        /** Two pitches in a row this close are the same. */
        const val AGREE_CENTS = 8.0
        private val CENTS_PER_RATIO = 1200 / ln(2.0)
    }
}
