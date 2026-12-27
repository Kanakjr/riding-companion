package bike.shared

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** A bump met on one or more rides. Each of [ways] is a road that led to it, ending at the bump. */
class KnownBump internal constructor(val spot: Spot, val heading: Float, val times: Int, val hit: Float, internal val ways: List<Way>) {
    /** Metres around [plane]'s origin, in the order ridden. */
    internal class Way(val plane: Plane, val pts: FloatArray)
}

/**
 * Every ride laid over the others. Always worked out from the saved seconds, so tuning [Road] also changes this.
 * [pieces] are short lines with a grade: 0 smooth, 1 fair, 2 rough, compared with all roads ridden.
 */
class RoadMap(val bumps: List<KnownBump>, val pieces: List<Pair<Int, List<Spot>>>, val metres: Double) {

    /** With the places the rider marked by hand, unless a ride has already felt one there. */
    fun with(marks: List<KnownBump>) = RoadMap(bumps + marks.filter { m -> bumps.none { metresBetween(it.spot, m.spot) < SAME && turned(it.heading, m.heading) < 50 } }, pieces, metres)

    /** The next known bump on the road we are on, and how far it is. [now] is the one already being warned about. */
    fun ahead(s: Spot, heading: Float, kmh: Float, now: KnownBump? = null): Pair<KnownBump, Float>? {
        if (kmh < 10) return null
        val lead = maxOf(LEAST_LEAD, kmh / 3.6f * LEAD_S)
        var best: Pair<KnownBump, Float>? = null
        for (b in bumps) {
            if (abs(b.spot.lat - s.lat) > 0.004 || abs(b.spot.lon - s.lon) > 0.006) continue
            // Once shown it stays until passed, instead of blinking at the edge.
            val left = b.ways.mapNotNull { left(it, s, heading) }.minOrNull() ?: continue
            if (left <= (if (b === now) lead * 1.4f else lead) && left < (best?.second ?: Float.MAX_VALUE)) best = b to left
        }
        return best
    }

    /** How much of this way is still to go, or null when we are not on it, go the other way, or are past the bump. */
    private fun left(w: KnownBump.Way, s: Spot, heading: Float): Float? {
        val x = w.plane.x(s); val y = w.plane.y(s); val p = w.pts
        var off = BESIDE; var out: Float? = null; var rest = 0f
        for (i in p.size / 2 - 2 downTo 0) {
            val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
            val long = hypot(bx - ax, by - ay)
            if (turned(heading, course(bx - ax, by - ay)) < 50) {
                val (d, t) = nearest(x, y, ax, ay, bx, by)
                if (d < off) { off = d; out = rest + long * (1 - t) }
            }
            rest += long
        }
        return out?.takeIf { it > 1 }
    }

    companion object {
        private const val LEAD_S = 6f            // up to two of these are lost on the way to the watch
        private const val LEAST_LEAD = 45f
        private const val BESIDE = 15f           // metres; a road next to ours is further away
        private const val SAME = 20.0            // metres; two rides place one hole this far apart at most
        private const val APPROACH = 230.0
        private const val CELL = 25f

        /** x east, y south; 0 is north, clockwise. */
        private fun course(x: Float, y: Float) = Math.toDegrees(atan2(x.toDouble(), -y.toDouble())).toFloat()
        private fun turned(a: Float, b: Float) = abs(((a - b) % 360 + 540) % 360 - 180)

        /** [rides] oldest first. */
        fun of(rides: List<List<RoadPoint>>): RoadMap {
            val known = ArrayList<KnownBump>()
            for (r in rides) for (b in Road.bumps(r)) {
                val (way, heading) = approach(r, r.indexOf(b)) ?: continue
                val i = known.indexOfFirst { metresBetween(it.spot, b.spot) < SAME && turned(it.heading, heading) < 50 }
                // The newest ride knows best where it is.
                if (i < 0) known.add(KnownBump(b.spot, heading, 1, b.hit, listOf(way)))
                else known[i] = known[i].let { KnownBump(b.spot, heading, it.times + 1, maxOf(it.hit, b.hit), (it.ways + way).takeLast(5)) }
            }
            return paint(rides, known)
        }

        /** A place marked by hand at the end of [trail], or null when we were hardly moving. */
        fun mark(trail: List<Spot>): KnownBump? = trail.map { RoadPoint(0, it, 0f, 0f, 0f, 0f) }.let { r ->
            if (r.isEmpty()) null else approach(r, r.size - 1)?.let { (way, heading) -> KnownBump(trail.last(), heading, 1, 0f, listOf(way)) }
        }

        /** The road before second [i], and the direction we came from. Seconds under 10 km/h are missing, so gaps are fine. */
        private fun approach(r: List<RoadPoint>, i: Int): Pair<KnownBump.Way, Float>? {
            val plane = Plane(r[i].spot); val back = arrayListOf(r[i].spot)
            var far = 0.0; var j = i - 1; var from: Spot? = null
            while (j >= 0 && far < APPROACH) {
                val step = metresBetween(r[j].spot, back.last())
                if (step > 60) break
                far += step; back.add(r[j].spot)
                if (from == null && far >= 20) from = r[j].spot
                j--
            }
            val f = from ?: return null
            back.reverse()
            val pts = FloatArray(back.size * 2) { if (it % 2 == 0) plane.x(back[it / 2]) else plane.y(back[it / 2]) }
            return KnownBump.Way(plane, simplify(pts, 4f)) to course(-plane.x(f), -plane.y(f))
        }

        private class Drawn(val t: Long, val ax: Float, val ay: Float, val bx: Float, val by: Float)

        private fun paint(rides: List<List<RoadPoint>>, known: List<KnownBump>): RoadMap {
            val plane = Plane(rides.firstOrNull { it.isNotEmpty() }?.first()?.spot ?: return RoadMap(known, emptyList(), 0.0))
            fun cell(x: Float, y: Float, dx: Int = 0, dy: Int = 0) = (floor(x / CELL).toLong() + dx) * 10_000_000 + floor(y / CELL).toLong() + dy
            fun cell(s: Spot) = cell(plane.x(s), plane.y(s))
            val felt = HashMap<Long, ArrayList<Float>>()
            for (r in rides) { val calm = Road.calm(r); r.forEachIndexed { i, p -> felt.getOrPut(cell(p.spot)) { ArrayList() }.add(calm[i]) } }
            val score = felt.mapValues { Road.middle(it.value) }
            val (fair, rough) = Road.limits(score.values.toList())

            val drawn = HashMap<Long, ArrayList<Drawn>>()
            /** Is there a line here already, from another time we came by? */
            fun seen(p: RoadPoint): Boolean {
                val x = plane.x(p.spot); val y = plane.y(p.spot)
                for (dx in -1..1) for (dy in -1..1) drawn[cell(x, y, dx, dy)]?.forEach { if (abs(it.t - p.t) > 60_000 && nearest(x, y, it.ax, it.ay, it.bx, it.by).first < 12) return true }
                return false
            }
            val out = ArrayList<Pair<Int, List<Spot>>>(); var metres = 0.0
            for (r in rides) {
                var line: ArrayList<Spot>? = null; var was = -1; var before = false
                for (i in r.indices) {
                    val b = r[i]; val old = seen(b)
                    val a = r.getOrNull(i - 1)?.takeIf { b.t - it.t < 4_000 }
                    if (a == null || old && before) line = null
                    else {
                        val v = score.getValue(cell(b.spot)); val g = if (v >= rough) 2 else if (v > fair) 1 else 0
                        if (line == null || g != was) { line = arrayListOf(a.spot); out.add(g to line); was = g }
                        line.add(b.spot); metres += metresBetween(a.spot, b.spot)
                        val d = Drawn(b.t, plane.x(a.spot), plane.y(a.spot), plane.x(b.spot), plane.y(b.spot))
                        drawn.getOrPut(cell(a.spot)) { ArrayList() }.add(d); if (cell(a.spot) != cell(b.spot)) drawn.getOrPut(cell(b.spot)) { ArrayList() }.add(d)
                    }
                    before = old
                }
            }
            return RoadMap(known, out, metres)
        }
    }
}
