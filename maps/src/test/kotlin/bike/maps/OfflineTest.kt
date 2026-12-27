package bike.maps

import bike.shared.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class OfflineTest {
    private val dir = System.getenv("BIKE_MAPS").orEmpty()
    private val gateway = Spot(18.9225, 72.8332); private val hajiAli = Spot(18.9800, 72.8120)

    @Test fun cityStreetsFitTheLink() {
        assumeTrue(dir.isNotEmpty())
        Roads(File(dir, "western-zone.map")).use { r ->
            assertTrue(r.covers(gateway)); assertFalse(r.covers(Spot(12.97, 77.59)))
            for (s in listOf(gateway, hajiAli)) {
                val t = System.nanoTime(); val lines = r.around(s); val ms = (System.nanoTime() - t) / 1_000_000
                val text = MapPack(1, lines, FloatArray(0)).encode()
                println("$s: ${lines.size} lines, ${lines.sumOf { it.pts.size / 2 }} points, big ${lines.count { it.big }}, ${text.length} bytes, $ms ms")
                assertTrue(lines.size > 40); assertTrue(text.length < 30_000)
            }
        }
    }

    @Test fun routesAcrossTheCity() {
        assumeTrue(dir.isNotEmpty())
        val t = System.nanoTime()
        val r = Router(File(dir), File("../phone/src/main/assets/brouter/moto.brf")).route(gateway, hajiAli)
        println("route ${r.length.toInt()} m, ${r.spots.size} points, ${(System.nanoTime() - t) / 1_000_000} ms")
        assertTrue(r.length in 7_500.0..14_000.0)
        assertTrue(metresBetween(r.spots.first(), gateway) < 200); assertTrue(metresBetween(r.spots.last(), hajiAli) < 200)
        val mid = r.locate(r.spots[r.spots.size / 2])
        assertTrue(mid.off < 5)
    }

    @Test fun findsTheNearestPump() {
        assumeTrue(dir.isNotEmpty())
        Roads(File(dir, "western-zone.map")).use { r ->
            for (s in listOf(gateway, hajiAli)) {
                val t = System.nanoTime(); val p = r.pump(s)!!
                println("pump ${p.second} ${metresBetween(s, p.first).toInt()} m, ${(System.nanoTime() - t) / 1_000_000} ms")
                assertTrue(metresBetween(s, p.first) < 3_000); assertTrue(Pumps.petrol(p.second))
            }
        }
    }

    /** Writes a made-up ride through Mumbai for the watch's demo screen. */
    @Test fun writesDemo() {
        assumeTrue(dir.isNotEmpty())
        val r = Router(File(dir), File("../phone/src/main/assets/brouter/moto.brf")).route(gateway, hajiAli)
        val (spots, _) = r.slice(0.0, 2_500.0); val here = r.slice(400.0, 401.0).first.first(); val plane = Plane(here)
        val start = r.locate(here).done
        val line = FloatArray(spots.size * 2) { if (it % 2 == 0) plane.x(spots[it / 2]) else plane.y(spots[it / 2]) }
        val pack = Roads(File(dir, "western-zone.map")).use { MapPack(5, it.around(here), simplify(line, 3f)) }
        val out = ArrayList(pack.messages())
        var done = start
        for (i in 0..40) {
            val (two, at) = r.slice(done, done + 1); val t = (done - at) / metresBetween(two[0], two[1]).coerceAtLeast(1.0)
            val s = Spot(two[0].lat + (two[1].lat - two[0].lat) * t, two[0].lon + (two[1].lon - two[0].lon) * t)
            val h = Math.toDegrees(kotlin.math.atan2((plane.x(two[1]) - plane.x(two[0])).toDouble(), (plane.y(two[0]) - plane.y(two[1])).toDouble()))
            out.add(Msg.of("pos", "map" to 5, "x" to Math.round(plane.x(s)), "y" to Math.round(plane.y(s)), "h" to Math.round(h), "rd" to Math.round(done), "line" to true))
            done += 12
        }
        File("build/demo.txt").writeText(out.joinToString("\n") { it.encode() })
        println("demo ${pack.messages().size} pieces")
    }

    @Test fun tileNames() { assertEquals("E70_N15.rd5", Router.tile(gateway)); assertEquals("W5_S5.rd5", Router.tile(Spot(-1.0, -1.0))) }
}
