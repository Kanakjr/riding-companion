package bike.shared

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class RoadTest {
    /** A made-up ride: [rpm] over time, road noise, potholes, braking and lean, on a tilted sensor. */
    private fun ride(hz: Double, seconds: Int, rpm: (Double) -> Double, shake: Double, road: Double = 0.0, holes: Map<Double, Double> = emptyMap(), lean: Boolean = false): List<RoadSecond> {
        val r = Random(4); val f = RoadFilter(hz); val out = ArrayList<RoadSecond>()
        var phase = 0.0; var n1 = 0.0; var n2 = 0.0; var t = 0.0; val fine = 8
        while (t < seconds) {
            var a = 0.0
            for (k in 0 until fine) { phase += 2 * PI * rpm(t) / 60 / (hz * fine) }
            // Single cylinder: half order, first and second.
            a += shake * (0.3 * sin(phase / 2) + sin(phase) + 0.4 * sin(2 * phase + 1))
            n1 += (r.nextGaussian() - n1) * 0.35; n2 += (n1 - n2) * 0.02; a += road * 2.2 * (n1 - n2)
            for ((at, size) in holes) if (t >= at && t < at + 0.09) a += size * sin((t - at) / 0.09 * 2 * PI)
            val side = if (lean) 2.5 * sin(2 * PI * t / 9) else 0.0; val brake = if (lean && t % 14 < 2) -4.0 else 0.0
            val v = 9.81 + a       // up in the world; the watch leans 40 degrees back
            f.add((t * 1e9).toLong(), side.toFloat(), (v * 0.64 + brake * 0.77).toFloat(), (v * 0.77 - brake * 0.64).toFloat())?.let(out::add)
            t += 1 / hz
        }
        return out
    }
    private fun points(l: List<RoadSecond>) = l.map { RoadPoint(it.hitAt / 1_000_000, Spot(20.0 + it.hitAt / 1e9 * 1e-4, 10.0), 40f, it.rough, it.hit, it.engine) }
    private fun rms(l: List<RoadSecond>) = sqrt(l.map { it.rough.toDouble() * it.rough }.average())
    private fun after(l: List<RoadSecond>, s: Int) = l.filter { it.endAt > s * 1_000_000_000L }

    @Test fun engineIsNotRoad() {
        for (hz in listOf(100.0, 200.0)) for (rpm in listOf(1400.0, 3000.0, 4500.0, 5950.0, 6050.0, 9000.0)) {
            val idle = after(ride(hz, 60, { rpm }, 6.0), 25)
            println("steady $hz Hz $rpm rpm: rough %.2f hit %.2f engine %.1f".format(rms(idle), idle.maxOf { it.hit }, idle.last().engine))
            assertTrue("$hz $rpm", (if (hz > 150) 0.3 else 1.0) > rms(idle) && idle.maxOf { it.hit } < 2.5)
        }
    }

    @Test fun revving() {
        for (hz in listOf(100.0, 200.0)) for ((name, f) in listOf<Pair<String, (Double) -> Double>>(
            "slow 1400-7000 in 20 s" to { t -> 4200 - 2800 * kotlin.math.cos(2 * PI * t / 40) }, "wobble" to { t -> 4500 + 120 * sin(t) })) {
            val l = after(ride(hz, 100, f, 6.0), 25)
            println("$name $hz Hz: rough %.2f hit %.2f, bumps ${Road.bumps(points(l)).size}".format(rms(l), l.maxOf { it.hit }))
            if (hz > 150) assertTrue(name, Road.bumps(points(l)).isEmpty())
        }
    }

    @Test fun holesAreFound() {
        for (hz in listOf(100.0, 200.0)) {
            val holes = mapOf(40.3 to 12.0, 52.7 to 8.0, 66.1 to 15.0)
            val l = after(ride(hz, 80, { t -> 4500 + 300 * sin(t / 3) }, 6.0, 0.8, holes, lean = true), 25)
            val found = Road.bumps(points(l)).map { it.t / 1000.0 }
            println("$hz Hz bumps at $found")
            if (hz > 150) assertTrue(found.size == 3 && holes.keys.all { h -> found.any { abs(it - h) < 0.35 } })
            val rest = l.filter { s -> holes.keys.none { abs(it + 0.05 - s.hitAt / 1e9) < 0.4 } }
            for ((at, size) in holes) {
                val s = l.filter { abs(it.hitAt / 1e9 - at) < 0.35 }.maxOf { it.hit }
                println("$hz Hz hole $size at $at: %.1f, elsewhere at most %.1f, rough %.2f".format(s, rest.maxOf { it.hit }, rms(rest)))
                assertTrue(s > 1.4 * rest.maxOf { it.hit })
            }
        }
    }

    @Test fun rougherRoadsScoreHigher() {
        val r = listOf(0.3, 1.0, 2.5).map { rms(after(ride(200.0, 60, { 4500.0 }, 6.0, it, lean = true), 25)) }
        println("roads: $r")
        assertTrue(r[1] > 1.8 * r[0] && r[2] > 1.8 * r[1])
    }

    @Test fun savedAndSent() {
        val p = RoadPoint(1_798_000_000_123, Spot(20.512345, 10.923456), 41.5f, 1.25f, 9.5f, 6.25f)
        assertTrue(RoadPoint.of(p.line().trim()) == p); assertTrue(RoadPoint.of("cut,off") == null)
        val u = Road.unpack(Road.pack(listOf(RoadSecond(5_000_000_000, 1.25f, 9.5f, 4_400_000_000, 6.25f)), 5_100_000_000)).single()
        assertTrue(u.first == 700L && u.second.toList() == listOf(1.25f, 9.5f, 6.25f)); assertTrue(Road.unpack("").isEmpty())
    }

    @Test fun gradesCompareWithinARide() {
        val l = List(100) { RoadPoint(it * 1000L, Spot(20.0 + it * 1e-4, 10.0), 30f, if (it in 40..49) 3f else 0.5f + it % 5 * 0.1f, 1f, 5f) }
        val g = Road.grades(l)
        assertTrue(g.subList(41, 49).all { it == 2 } && g.take(38).none { it == 2 })
    }
}
