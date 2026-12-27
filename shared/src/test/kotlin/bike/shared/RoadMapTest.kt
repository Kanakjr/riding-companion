package bike.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class RoadMapTest {
    @Test fun aMarkWarnsOnlyTheSameWay() {
        val trail = List(30) { Spot(20.0 + it * 0.0001, 10.0) }          // north, 11 m a second
        val b = RoadMap.mark(trail)!!
        val m = RoadMap(emptyList(), emptyList(), 0.0).with(listOf(b))
        val before = Spot(trail.last().lat - 0.0004, 10.0)
        assertTrue(m.ahead(before, 0f, 40f) != null)
        assertTrue(m.ahead(before, 180f, 40f) == null)
        assertTrue(RoadMap.mark(List(30) { Spot(20.0, 10.0) }) == null)
        assertTrue(m.with(listOf(b)).bumps.size == 1)
    }

    private val home = Spot(20.0, 10.0)
    private fun at(x: Double, y: Double) = Spot(home.lat - y / 111_320, home.lon + x / (111_320 * cos(home.lat * PI / 180)))
    /** One second a point along [path] (x east, y south), with bumps at the seconds in [hits]. */
    private fun ride(start: Long, seconds: Int, hits: Set<Int> = emptySet(), rough: (Int) -> Float = { 0.6f + it % 5 * 0.05f }, kmh: Float = 40f, path: (Int) -> Pair<Double, Double>) =
        List(seconds) { i -> val (x, y) = path(i); RoadPoint(start + i * 1_000L, at(x, y), kmh, rough(i), if (i in hits) 12f else 1.5f, 5f) }
    private val step = 40 / 3.6
    private fun east(start: Long, y: Double = 0.0, shift: Double = 0.0, hits: Set<Int> = setOf(50)) = ride(start, 100, hits) { it * step + shift to y }
    private val hole = 50 * step

    @Test fun twoRidesOneHole() {
        val m = RoadMap.of(listOf(east(0), east(9_000_000, 6.0, 5.0)))
        assertEquals(1, m.bumps.size); assertEquals(2, m.bumps[0].times)
        // The second ride lies on the first and is not a second road.
        assertTrue("${m.metres}", m.metres in 1_050.0..1_150.0)
        assertEquals(90f, m.bumps[0].heading, 3f)
    }

    @Test fun warnsInTimeAndClears() {
        val m = RoadMap.of(listOf(east(0)))
        assertNull(m.ahead(at(hole - 120, 4.0), 90f, 40f))
        val w = m.ahead(at(hole - 60, 4.0), 84f, 40f)!!
        assertEquals(60f, w.second, 2f)
        assertNotNull("faster means earlier", m.ahead(at(hole - 120, 4.0), 90f, 80f))
        assertNotNull("stays once shown", m.ahead(at(hole - 80, 4.0), 90f, 40f, w.first)); assertNull(m.ahead(at(hole - 80, 4.0), 90f, 40f))
        assertNull("passed", m.ahead(at(hole + 5, 4.0), 90f, 40f)); assertNull("walking pace", m.ahead(at(hole - 20, 0.0), 90f, 5f))
    }

    @Test fun notForOtherRoads() {
        val m = RoadMap.of(listOf(east(0)))
        assertNull("other way", m.ahead(at(hole - 40, 0.0), 270f, 40f))
        assertNull("coming back", m.ahead(at(hole + 40, 0.0), 270f, 40f))
        assertNull("road beside", m.ahead(at(hole - 40, 25.0), 90f, 40f))
        assertNull("crossing", m.ahead(at(hole - 40, 0.0), 0f, 40f))
    }

    @Test fun roundACorner() {
        // East, then north; the hole is 30 m after the corner.
        val path = { i: Int -> val d = i * step; if (d < 500) d to 0.0 else 500.0 to -(d - 500) }
        val i = ((530) / step).toInt() + 1; val m = RoadMap.of(listOf(ride(0, 100, setOf(i), path = path)))
        assertEquals(1, m.bumps.size)
        val left = m.ahead(at(480.0, 0.0), 90f, 40f)!!.second
        assertEquals(20 + i * step - 500, left.toDouble(), 5.0)
        assertNull("straight on at the corner", m.ahead(at(530.0, 0.0), 90f, 40f))
    }

    @Test fun aDodgedHoleStays() {
        val m = RoadMap.of(listOf(east(0), east(9_000_000, hits = emptySet()), east(18_000_000, hits = emptySet())))
        assertEquals(1, m.bumps.size); assertNotNull(m.ahead(at(hole - 40, 0.0), 90f, 40f))
    }

    @Test fun bothDirectionsAreTwo() {
        val back = ride(9_000_000, 100, setOf(49)) { (99 - it) * step to 5.0 }
        assertEquals(2, RoadMap.of(listOf(east(0), back)).bumps.size)
    }

    @Test fun gradesAcrossRides() {
        // Within its own ride each road would be half fair; together one is plainly smooth and one rough.
        val good = ride(0, 200, rough = { 0.4f + it % 7 * 0.01f }) { it * step to 0.0 }
        val bad = ride(9_000_000, 60, rough = { 2.5f + it % 7 * 0.01f }) { it * step to 600.0 }
        val m = RoadMap.of(listOf(good, bad))
        fun shares(south: Boolean) = m.pieces.filter { (it.second[0].lat < at(0.0, 300.0).lat) == south }.flatMap { p -> List(p.second.size - 1) { p.first } }
        assertTrue(shares(true).count { it == 2 } > 50); assertTrue(shares(false).none { it == 2 })
    }

    @Test fun nothingRidden() { val m = RoadMap.of(listOf(emptyList())); assertTrue(m.bumps.isEmpty() && m.pieces.isEmpty()); assertNull(m.ahead(home, 0f, 40f)) }

    @Test fun manyRidesAreQuick() {
        val rides = List(150) { n -> ride(n * 9_000_000L, 2_400, setOf(100, 900 + n % 40 * 10)) { i -> val a = i / 380.0; (4_000 + n % 12 * 60) * cos(a) to (4_000 + n % 12 * 60) * sin(a) } }
        var t = System.nanoTime(); val m = RoadMap.of(rides); println("150 rides: ${(System.nanoTime() - t) / 1_000_000} ms, ${m.bumps.size} bumps, ${m.pieces.size} pieces")
        t = System.nanoTime(); repeat(1_000) { m.ahead(rides[0][90].spot, 180f, 40f) }; println("one look ahead: ${(System.nanoTime() - t) / 1_000_000} us")
    }
}
