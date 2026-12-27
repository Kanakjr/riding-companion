package bike.shared

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

data class Spot(val lat: Double, val lon: Double)

/** Flat metres around a spot: x east, y south (as on a screen). Good to a few metres over some kilometres. */
class Plane(val origin: Spot) {
    private val ky = 111_320.0
    private val kx = 111_320.0 * cos(origin.lat * PI / 180)
    fun x(s: Spot) = ((s.lon - origin.lon) * kx).toFloat()
    fun y(s: Spot) = ((origin.lat - s.lat) * ky).toFloat()
}

fun metresBetween(a: Spot, b: Spot) = Plane(a).let { hypot(it.x(b), it.y(b)).toDouble() }

/** A line in plane metres: x0, y0, x1, y1... [big] marks main roads. */
class Line(val big: Boolean, val pts: FloatArray)

/** Everything the watch needs to draw the streets around one spot. */
class MapPack(val id: Int, val lines: List<Line>, val route: FloatArray) {
    fun encode(): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { o ->
            fun line(p: FloatArray) { o.writeShort(p.size / 2); for (v in p) o.writeShort(v.toInt().coerceIn(-32_000, 32_000)) }
            o.writeInt(id); o.writeShort(lines.size)
            for (l in lines) { o.writeByte(if (l.big) 1 else 0); line(l.pts) }
            line(route)
        }
        return Base64.getEncoder().withoutPadding().encodeToString(bytes.toByteArray())
    }

    /** Small pieces, so a turn never has to wait behind a whole map. */
    fun messages(): List<Msg> = encode().chunked(1_800).let { parts ->
        parts.mapIndexed { i, d -> Msg.of("map", "id" to id, "i" to i, "n" to parts.size, "d" to d) }
    }

    /** Puts the pieces back together; a missing or mixed piece starts over. */
    class Joiner {
        private var id = -1; private val text = StringBuilder(); private var next = 0
        fun add(m: Msg): MapPack? {
            val i = m.int("i") ?: return null
            if (i == 0) { id = m.int("id") ?: return null; text.setLength(0); next = 0 }
            if (i != next || m.int("id") != id) { next = -1; return null }
            text.append(m["d"] ?: return null); next++
            return if (next == m.int("n")) decode(text.toString()) else null
        }
    }

    companion object {
        fun decode(s: String): MapPack? = try {
            DataInputStream(Base64.getDecoder().decode(s).inputStream()).use { i ->
                fun line() = FloatArray(i.readUnsignedShort() * 2) { i.readShort().toFloat() }
                val id = i.readInt()
                val lines = List(i.readUnsignedShort()) { Line(i.readByte().toInt() == 1, line()) }
                MapPack(id, lines, line())
            }
        } catch (e: Exception) { null }
    }
}

/** Drops points that sit within [tolerance] metres of a straight line (Douglas-Peucker). */
fun simplify(p: FloatArray, tolerance: Float): FloatArray {
    val n = p.size / 2
    if (n < 3) return p
    val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true
    val stack = ArrayDeque<Pair<Int, Int>>(); stack.add(0 to n - 1)
    while (stack.isNotEmpty()) {
        val (a, b) = stack.removeLast()
        var far = 0f; var at = -1
        for (i in a + 1 until b) {
            val d = nearest(p[i * 2], p[i * 2 + 1], p[a * 2], p[a * 2 + 1], p[b * 2], p[b * 2 + 1]).first
            if (d > far) { far = d; at = i }
        }
        if (far > tolerance) { keep[at] = true; stack.add(a to at); stack.add(at to b) }
    }
    val out = FloatArray(keep.count { it } * 2); var k = 0
    for (i in 0 until n) if (keep[i]) { out[k++] = p[i * 2]; out[k++] = p[i * 2 + 1] }
    return out
}

/** Distance from a point to a segment, and how far along it (0..1) the nearest place is. */
fun nearest(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Pair<Float, Float> {
    val dx = bx - ax; val dy = by - ay; val l = dx * dx + dy * dy
    val t = if (l == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0f, 1f)
    return hypot(px - ax - t * dx, py - ay - t * dy) to t
}

/** Our own route: where we are on it, how much is left, and whether we have left it. */
class Route(val spots: List<Spot>) {
    private val step = DoubleArray(spots.size)
    val length: Double
    private var at = 0

    init {
        for (i in 1 until spots.size) step[i] = step[i - 1] + metresBetween(spots[i - 1], spots[i])
        length = step.lastOrNull() ?: 0.0
    }

    class Place(val index: Int, val done: Double, val off: Double)

    /** Looks near the last known place first so a road that crosses itself does not confuse it. */
    fun locate(s: Spot): Place {
        fun search(from: Int, to: Int): Place {
            val plane = Plane(s); var best = Place(from, step[from], Double.MAX_VALUE)
            for (i in from until to) {
                val (d, t) = nearest(0f, 0f, plane.x(spots[i]), plane.y(spots[i]), plane.x(spots[i + 1]), plane.y(spots[i + 1]))
                if (d < best.off) best = Place(i, step[i] + (step[i + 1] - step[i]) * t, d.toDouble())
            }
            return best
        }
        if (spots.size < 2) return Place(0, 0.0, 0.0)
        var end = at; while (end < spots.size - 1 && step[end] - step[at] < 1_500) end++
        var p = search(maxOf(at - 3, 0), maxOf(end, minOf(at + 1, spots.size - 1)))
        if (p.off > 60) p = search(0, spots.size - 1)
        if (p.off <= 60) at = p.index
        return p
    }

    /** The points between two distances along the route, and the distance the first one is at. */
    fun slice(from: Double, to: Double): Pair<List<Spot>, Double> {
        var a = 0; while (a < spots.size - 1 && step[a + 1] <= from) a++
        var b = a; while (b < spots.size - 1 && step[b] < to) b++
        return spots.subList(a, b + 1) to step[a]
    }

    companion object {
        /** Google's remaining distance must roughly match ours, or our line is showing a different road. */
        fun agrees(ours: Double, google: Double?) = google == null || abs(ours - google) <= maxOf(400.0, google * 0.12)
    }

    /** The place [m] metres along. */
    fun spot(m: Double) = at(m)

    private fun at(m: Double): Spot {
        val d = m.coerceIn(0.0, length)
        var i = step.binarySearch(d).let { if (it < 0) -it - 2 else it }.coerceIn(0, spots.size - 2)
        while (i < spots.size - 2 && step[i + 1] == step[i]) i++
        val t = if (step[i + 1] > step[i]) (d - step[i]) / (step[i + 1] - step[i]) else 0.0
        return Spot(spots[i].lat + (spots[i + 1].lat - spots[i].lat) * t, spots[i].lon + (spots[i + 1].lon - spots[i].lon) * t)
    }

    /** How sharply the route bends there, in degrees; right is positive. */
    private fun bend(m: Double): Double {
        val c = at(m); val p = Plane(c); val a = at(m - 35); val b = at(m + 35)
        val into = Math.toDegrees(atan2(-p.x(a).toDouble(), p.y(a).toDouble())); val out = Math.toDegrees(atan2(p.x(b).toDouble(), -p.y(b).toDouble()))
        return ((out - into) % 360 + 540) % 360 - 180
    }

    /** Does our route turn the way Google says, where Google says? Null when that cannot be judged. */
    fun turns(done: Double, metres: Int?, arrow: String?): Boolean? {
        val right = when (arrow) { "right", "sharp_right" -> true; "left", "sharp_left" -> false; else -> return null }
        if (metres == null || metres > 3_000 || spots.size < 2) return null
        val slack = maxOf(80.0, metres * 0.12)
        var m = done + metres - slack
        while (m <= done + metres + slack) { val b = bend(m); if (if (right) b > 35 else b < -35) return true; m += 10 }
        return false
    }
}

/** Finds the place in a Google Maps link or shared text. */
object MapsLink {
    private const val N = """(-?\d{1,3}\.\d+)"""
    private val EXACT = listOf(Regex("!3d$N!4d$N"), Regex("[?&](?:q|query|destination|ll)=(?:loc:)?$N,\\+?$N"),
        Regex("/(?:search|place|dir)/(?:[^/]*/)?$N,\\+?$N"), Regex("^geo:$N,$N"))
    private val CENTRE = Regex("@$N,$N")
    fun url(text: String) = Regex("""https?://\S+""").find(text)?.value
    fun name(text: String) = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("http") }

    fun spot(url: String): Spot? {
        val u = url.replace("%2C", ",").replace("%2c", ",").replace("%21", "!")
        val m = EXACT.firstNotNullOfOrNull { it.find(u) } ?: CENTRE.find(u) ?: return null
        val s = Spot(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
        return s.takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 && (it.lat != 0.0 || it.lon != 0.0) }
    }

    /** Only Google's own addresses are ever opened. */
    fun trusted(url: String): Boolean {
        val u = try { java.net.URI(url) } catch (e: Exception) { return false }
        val h = u.host?.lowercase() ?: return false
        return u.scheme == "https" && u.userInfo == null &&
            (h == "goo.gl" || h.endsWith(".goo.gl") || h == "google.com" || h.endsWith(".google.com") || h == "google.co.in" || h.endsWith(".google.co.in"))
    }
}
