package bike.shared

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One second of road. [rough] and [hit] in m/s², [hitAt] on the clock of the samples (ns); [engine] is the fast shaking left out. */
data class RoadSecond(val endAt: Long, val rough: Float, val hit: Float, val hitAt: Long, val engine: Float)

private class Biquad(hz: Double, cut: Double, high: Boolean, q: Double = 0.7071) {
    private val b0: Double; private val b1: Double; private val b2: Double; private val a1: Double; private val a2: Double
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    init {
        val w = 2 * PI * cut / hz; val c = cos(w); val al = sin(w) / (2 * q); val a0 = 1 + al
        b1 = (if (high) -(1 + c) else 1 - c) / a0; b0 = (if (high) (1 + c) / 2 else (1 - c) / 2) / a0; b2 = b0
        a1 = -2 * c / a0; a2 = (1 - al) / a0
    }
    fun next(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
}

/**
 * Pulls the road out of the shaking of a handlebar. Three steps:
 * 1. only the up and down part, whichever way the watch sits;
 * 2. only 1 to 20 Hz, where wheels and suspension move; the engine is mostly faster;
 * 3. an engine is a steady tone and a road is not. Whatever can be foretold from [AHEAD] samples earlier is
 *    engine and is taken away. This also catches tones the sensor is too slow to see properly.
 */
class RoadFilter(private val hz: Double) {
    private val step = Math.max(1, Math.round(hz / 50).toInt())
    private val low1 = Biquad(hz, 20.0, false, 0.541); private val low2 = Biquad(hz, 20.0, false, 1.307)
    private val high = Biquad(hz, 1.0, true)
    private val slow = 1 / (hz * 2)
    private var gx = 0.0; private var gy = 0.0; private var gz = 0.0
    private var n = 0L

    private val past = DoubleArray(ORDER + AHEAD); private var p = 0
    private val w = DoubleArray(ORDER)
    private var level = 0.1

    private var from = 0L; private var sum = 0.0; private var count = 0; private var top = 0.0; private var topAt = 0L
    private var fast = 0.0; private var fastCount = 0

    /** Returns a finished second now and then. [t] in ns. */
    fun add(t: Long, x: Float, y: Float, z: Float): RoadSecond? {
        if (n == 0L) { gx = x.toDouble(); gy = y.toDouble(); gz = z.toDouble(); from = t }
        n++
        gx += (x - gx) * slow; gy += (y - gy) * slow; gz += (z - gz) * slow
        val g = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1.0)
        val up = high.next((x * gx + y * gy + z * gz) / g - g)
        val band = low2.next(low1.next(up))
        fast += (up - band) * (up - band); fastCount++
        if (n % step == 0L) {
            val road = surprise(band)
            // The filters need a few seconds to settle.
            if (n > hz * 4) { sum += road * road; count++; if (abs(road) > top) { top = abs(road); topAt = t } }
        }
        if (t - from < 1_000_000_000L) return null
        val out = if (count == 0) null else RoadSecond(t, sqrt(sum / count).toFloat(), top.toFloat(), topAt, sqrt(fast / fastCount).toFloat())
        from = t; sum = 0.0; count = 0; top = 0.0; fast = 0.0; fastCount = 0
        return out
    }

    private fun surprise(v: Double): Double {
        val size = past.size
        var guess = 0.0; var power = 0.0
        for (i in 0 until ORDER) { val o = past[(p - AHEAD - i + 2 * size) % size]; guess += w[i] * o; power += o * o }
        val e = v - guess
        // One big hit must not teach it anything.
        val learn = e.coerceIn(-2.5 * level, 2.5 * level)
        level += (abs(e).coerceAtMost(4 * level) - level) * 0.02
        level = level.coerceAtLeast(0.02)
        val k = RATE * learn / (power + 0.5)
        for (i in 0 until ORDER) w[i] = w[i] * 0.9998 + k * past[(p - AHEAD - i + 2 * size) % size]
        past[p] = v; p = (p + 1) % size
        return e
    }

    companion object { private const val ORDER = 24; private const val AHEAD = 12; private const val RATE = 0.04 }
}

/** One second of a ride, on the map. [t] is the phone's clock in ms. */
data class RoadPoint(val t: Long, val spot: Spot, val kmh: Float, val rough: Float, val hit: Float, val engine: Float) {
    fun line() = "$t,${"%.6f,%.6f,%.1f,%.2f,%.2f,%.2f".format(java.util.Locale.US, spot.lat, spot.lon, kmh, rough, hit, engine)}\n"
    /** The same road shakes more the faster we go; brought to 30 km/h. */
    val score get() = rough * sqrt(30f / kmh.coerceIn(10f, 90f))

    companion object {
        fun of(l: String): RoadPoint? = l.split(',').let { p ->
            if (p.size != 7) null else try { RoadPoint(p[0].toLong(), Spot(p[1].toDouble(), p[2].toDouble()), p[3].toFloat(), p[4].toFloat(), p[5].toFloat(), p[6].toFloat()) } catch (e: NumberFormatException) { null }
        }
    }
}

/** The numbers here are first guesses. Rides keep the measurements, so old rides follow when these are tuned. */
object Road {
    const val LEAST_HIT = 5f

    internal fun middle(v: List<Float>) = if (v.isEmpty()) 0f else v.sorted()[v.size / 2]

    /** Sharp single hits. Revving also gets through a little, but it goes on for seconds and a hole does not. */
    fun bumps(ride: List<RoadPoint>): List<RoadPoint> {
        val usual = middle(ride.map { it.rough })
        val out = ArrayList<RoadPoint>()
        for ((i, p) in ride.withIndex()) {
            if (p.hit < LEAST_HIT || p.hit < 3.5f * usual) continue
            val near = (maxOf(0, i - 5)..minOf(ride.size - 1, i + 5)).filter { it != i && abs(ride[it].t - p.t) < 7_000 }.map { ride[it].hit }
            if (p.hit < 2.2f * middle(near)) continue
            val last = out.lastOrNull()
            // Both wheels, or a hit on the edge of two seconds, are one hole.
            if (last != null && p.t - last.t < 2_500 && metresBetween(last.spot, p.spot) < 15) { if (p.hit > last.hit) out[out.size - 1] = p } else out.add(p)
        }
        return out
    }

    /** 0 smooth, 1 fair, 2 rough, for each second, compared with the rest of the same ride. */
    fun grades(ride: List<RoadPoint>): List<Int> {
        if (ride.size < 20) return ride.map { 0 }
        val s = calm(ride); val (fair, rough) = limits(s)
        return s.map { if (it >= rough) 2 else if (it > fair) 1 else 0 }
    }

    /** Seven seconds together: a road does not change every second. */
    internal fun calm(ride: List<RoadPoint>) = ride.indices.map { i -> middle((maxOf(0, i - 3)..minOf(ride.size - 1, i + 3)).map { ride[it].score }) }

    /** Where fair begins and where rough begins. */
    internal fun limits(s: List<Float>): Pair<Float, Float> {
        if (s.size < 20) return Float.MAX_VALUE to Float.MAX_VALUE
        val o = s.sorted(); val fair = o[o.size / 2]
        return fair to maxOf(o[o.size * 85 / 100], fair * 1.3f)
    }

    /** How the watch packs seconds into its reply, and back. [now] is the watch's clock in ns. */
    fun pack(l: List<RoadSecond>, now: Long) = l.joinToString(";") { "${(now - it.hitAt) / 1_000_000},${Math.round(it.rough * 100)},${Math.round(it.hit * 100)},${Math.round(it.engine * 100)}" }

    /** Age in ms, then rough, hit and engine. */
    fun unpack(s: String): List<Pair<Long, FloatArray>> = s.split(';').mapNotNull { e ->
        val p = e.split(',').mapNotNull { it.toLongOrNull() }
        if (p.size == 4 && p[0] >= 0) p[0] to floatArrayOf(p[1] / 100f, p[2] / 100f, p[3] / 100f) else null
    }
}
