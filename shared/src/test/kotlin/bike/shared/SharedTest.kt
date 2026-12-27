package bike.shared

import bike.shared.Verdicts.Status.*
import org.junit.Assert.*
import org.junit.Test

class SharedTest {
    private fun e(t: Long, type: String, vararg f: Pair<String, Any?>) = Msg.of(type, "t" to t, *f)
    private fun pongs(from: Long, to: Long) = (from..to step 1000).map { e(it, "pong") }
    private val m = 60_000L

    @Test fun messagesSurviveEncodingAndChunking() {
        val msg = Msg.of("maps", "road" to "A=B\tC\nD\\E", "icon" to "x".repeat(3000))
        assertEquals(msg, Msg.decode(msg.encode()))
        val r = Reassembler()
        val packets = Frames.split(msg, 23)
        assertTrue(packets.size > 100 && packets.all { it.size <= 20 })
        assertEquals(msg, packets.map { r.add(it) }.last())
        assertNull(r.add(packets[1]))
    }

    @Test fun soakNeedsTimeNoLongDropsAndASeenNewerWatch() {
        val start = e(0, "soak_start", "newer" to "connected")
        val good = listOf(start) + pongs(0, 30 * m)
        assertEquals(WAITING, Verdicts.soak(listOf(start) + pongs(0, 5 * m), 5 * m).status)
        assertEquals(PASS, Verdicts.soak(good, 30 * m).status)
        assertEquals(FAIL, Verdicts.soak(good.filterNot { it.long("t")!! in m..(m + 15_000) }, 30 * m).status)
        assertEquals(FAIL, Verdicts.soak(good + e(m, "newer_down"), 30 * m).status)
        assertEquals(PASS, Verdicts.soak(good + e(40 * m, "newer_down"), 41 * m).status)
        val unseen = listOf(e(0, "soak_start", "newer" to "unknown")) + pongs(0, 30 * m)
        assertEquals(INCONCLUSIVE, Verdicts.soak(unseen, 30 * m).status)
        assertEquals(PASS, Verdicts.soak(unseen + e(30 * m, "newer_answer", "stayed" to "yes"), 30 * m).status)
    }

    @Test fun walkTimesFromImBack() {
        val base = listOf(e(0, "walk_start"), e(10_000, "link_down"))
        assertEquals(PASS, Verdicts.walk(base + e(40_000, "im_back") + e(45_000, "link_up"), 50_000).status)
        assertEquals(FAIL, Verdicts.walk(base + e(40_000, "im_back") + e(52_000, "link_up"), 60_000).status)
        assertEquals(PASS, Verdicts.walk(base + e(30_000, "link_up") + e(40_000, "im_back"), 50_000).status)
        assertEquals(WAITING, Verdicts.walk(listOf(e(0, "walk_start")), 50_000).status)
    }

    @Test fun alwaysOnFailsWhenCoveredAndDoesNotPassOnSilence() {
        val beats = (0..180).map { e(it * 10_000L, "beat", "resumed" to true, "focus" to true, "interactive" to true) }
        val start = e(0, "on_start")
        assertEquals(PASS, Verdicts.alwaysOn(listOf(start) + beats, 30 * m).status)
        assertEquals(FAIL, Verdicts.alwaysOn(listOf(start) + beats + e(m, "focus_lost"), 30 * m).status)
        assertEquals(INCONCLUSIVE, Verdicts.alwaysOn(listOf(start), 30 * m).status)
        assertEquals(INCONCLUSIVE, Verdicts.alwaysOn(listOf(start) + beats.map { it.with("plugged" to false) }, 30 * m).status)
    }

    @Test fun heatStopsAt45() {
        val start = e(0, "heat_start", "label" to "sun", "air" to "33")
        val s = (0..45).map { e(it * m, "sample", "temp" to "40.0", "why" to "minute") }
        val run = Verdicts.heatRuns(listOf(start) + s, 45 * m).single()
        assertEquals(PASS, run.status)
        assertEquals(7.0, run.rise!!, 0.001)
        assertEquals(FAIL, Verdicts.heat(listOf(start, e(m, "sample", "temp" to "45.0")), 2 * m).status)
    }

    @Test fun selfStartNeedsBootAndPower() {
        fun r(trigger: String, ok: Boolean) = e(1, "start_result", "trigger" to trigger, "method" to "direct", "ok" to ok)
        assertEquals(WAITING, Verdicts.selfStart(listOf(r("boot", true))).status)
        assertEquals(PASS, Verdicts.selfStart(listOf(r("boot", true), r("power", true))).status)
        assertEquals(FAIL, Verdicts.selfStart(listOf(r("boot", true), r("power", false))).status)
    }

    @Test fun mapsTextIsParsed() {
        val t = Nav.parse(listOf("200 m", "Turn left onto Mill Road", "12 min · 4.1 km"))
        assertEquals(Nav.Turn("left", "200 m", "Turn left onto Mill Road"), t)
        val one = Nav.parse(listOf("1.2 km - Outer Ring Road"))
        assertEquals("1.2 km", one.distance)
        assertEquals("Outer Ring Road", one.road)
        assertNull(Nav.parse(listOf("Rerouting")).distance)
    }

    @Test fun roadsAndDistancesAreShortened() {
        assertEquals("Garden Park Town Main Rd", Nav.shortRoad("Turn right onto Garden Park Town Main Rd"))
        assertEquals("Exit 3", Nav.shortRoad("At the roundabout, take the 3rd exit onto Station Rd"))
        assertEquals("NH 1", Nav.shortRoad("Continue straight to stay on NH 1"))
        assertEquals("", Nav.shortRoad("Turn right"))
        assertEquals("Church Rd", Nav.shortRoad("Church Road"))
        assertEquals("Turnpike Rd", Nav.shortRoad("Turnpike Road"))
        assertEquals("sharp_right", Nav.arrowFor("Sharp right onto Mill Rd"))
        assertEquals(1200, Nav.metres("1.2 km")); assertEquals(650, Nav.metres("650 m")); assertEquals(null, Nav.metres("2 mi"))
        assertEquals("Now" to "", Nav.show(8, null)); assertEquals("1.0" to "km", Nav.show(997, null))
        assertEquals("1.2" to "km", Nav.show(1240, null)); assertEquals("0.3" to "mi", Nav.show(null, "0.3 mi"))
    }

    @Test fun mapsPassesOnlyWhenTheWatchShowedIt() {
        val good = e(1, "maps", "id" to 1, "icon" to true, "distance" to "200 m", "road" to "Mill Road")
        assertEquals(WAITING, Verdicts.maps(listOf(good)).status)
        assertEquals(PASS, Verdicts.maps(listOf(good, e(2, "nav_shown", "id" to 9, "nav" to 1))).status)
        assertEquals(FAIL, Verdicts.maps(listOf(e(1, "maps", "id" to 2, "icon" to false))).status)
    }

    @Test fun flatStartNeedsAnEmptyBattery() {
        val mark = e(0, "flat_on_charger")
        assertEquals(PASS, Verdicts.flat(listOf(mark, e(m, "boot", "lastLevel" to 1), e(2 * m, "link_up"))).status)
        assertEquals(INCONCLUSIVE, Verdicts.flat(listOf(mark, e(m, "boot", "lastLevel" to 60))).status)
        assertEquals(FAIL, Verdicts.flat(listOf(mark, e(30 * m, "flat_gave_up"))).status)
        assertEquals(FAIL, Verdicts.flat(listOf(mark, e(m, "boot", "lastLevel" to 1), e(30 * m, "flat_gave_up"))).status)
    }
}
