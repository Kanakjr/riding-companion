package bike.shared

import org.junit.Assert.*
import org.junit.Test

class GeoTest {
    @Test fun packSurvivesTheLink() {
        val p = MapPack.decode(MapPack(7, listOf(Line(true, floatArrayOf(-10f, 20f, 30f, -900f))), floatArrayOf(0f, 0f, 5f, 6f)).encode())!!
        assertEquals(7, p.id); assertTrue(p.lines[0].big)
        assertArrayEquals(floatArrayOf(-10f, 20f, 30f, -900f), p.lines[0].pts, 0f); assertEquals(4, p.route.size)
        assertNull(MapPack.decode("nonsense!"))
    }

    @Test fun mapPiecesJoin() {
        val line = FloatArray(4_000) { (it * 37 % 900).toFloat() }
        val parts = MapPack(9, listOf(Line(false, line)), floatArrayOf()).messages()
        assertTrue(parts.size > 3)
        val j = MapPack.Joiner()
        assertEquals(listOf(9), parts.mapNotNull { j.add(Msg.decode(it.encode())!!) }.map { it.id })
        assertNull((parts.take(1) + parts.drop(2)).firstNotNullOfOrNull { j.add(it) })
        assertEquals(9, parts.firstNotNullOfOrNull { j.add(it) }?.id)
    }

    @Test fun simplifyKeepsCorners() =
        assertArrayEquals(floatArrayOf(0f, 0f, 100f, 0f, 100f, 100f), simplify(floatArrayOf(0f, 0f, 50f, 1f, 100f, 0f, 100f, 100f), 4f), 0f)

    @Test fun routeProgressAndDisagreement() {
        val r = Route(listOf(Spot(20.0, 10.0), Spot(20.01, 10.0), Spot(20.01, 10.01)))
        val p = r.locate(Spot(20.005, 10.0001))
        assertEquals(556.0, p.done, 5.0); assertTrue(p.off < 15)
        assertTrue(r.locate(Spot(20.005, 10.005)).off > 400)
        val done = p.done                      // goes north, then turns right 1113 m from the start
        assertEquals(true, r.turns(done, 550, "right")); assertEquals(false, r.turns(done, 550, "left"))
        assertEquals(false, r.turns(done, 200, "right")); assertNull(r.turns(done, 550, "straight"))
        assertTrue(Route.agrees(2_000.0, 2_300.0)); assertFalse(Route.agrees(2_000.0, 4_000.0)); assertTrue(Route.agrees(10.0, null))
    }

    @Test fun findsPlacesInLinks() {
        assertEquals(Spot(20.5150, 10.9270), MapsLink.spot("https://www.google.com/maps/place/X/@20.1,10.1,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d20.5150!4d10.9270"))
        assertEquals(Spot(20.5, 10.9), MapsLink.spot("https://maps.google.com/?q=20.5%2C10.9"))
        assertEquals(Spot(20.5, 10.9), MapsLink.spot("https://www.google.com/maps/search/20.5,+10.9?entry=tts"))
        assertNull(MapsLink.spot("https://maps.google.com/?q=Some+Cafe"))
        assertEquals("Lake Cafe", MapsLink.name("Lake Cafe\nhttps://maps.app.goo.gl/abc"))
        assertTrue(MapsLink.trusted("https://maps.app.goo.gl/abc")); assertFalse(MapsLink.trusted("https://google.com.evil.example/x"))
        assertFalse(MapsLink.trusted("http://maps.google.com/")); assertFalse(MapsLink.trusted("https://google.com@evil.example/"))
    }
}
