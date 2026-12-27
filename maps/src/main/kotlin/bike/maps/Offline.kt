package bike.maps

import bike.shared.Line
import bike.shared.Plane
import bike.shared.Pumps
import bike.shared.Route
import bike.shared.Spot
import bike.shared.nearest
import bike.shared.simplify
import btools.router.OsmNodeNamed
import btools.router.RoutingContext
import btools.router.RoutingEngine
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.io.File
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.tan

/** Reads the streets around a spot from a Mapsforge file. Not thread safe: use one thread. */
class Roads(file: File) : AutoCloseable {
    private val map = MapFile(file)
    fun covers(s: Spot) = map.boundingBox().contains(s.lat, s.lon)
    override fun close() = map.close()

    fun around(s: Spot, radius: Float = 1_200f, maxPoints: Int = 1_500): List<Line> {
        val zoom = if (radius <= 2_500) 15 else if (radius <= 10_000) 13 else if (radius <= 40_000) 11 else 9
        val tolerance = maxOf(4f, radius / 500)
        val plane = Plane(s)
        val dLat = radius / 111_320.0; val dLon = dLat / cos(s.lat * PI / 180)
        val found = LinkedHashMap<Int, Triple<Line, Float, Int>>()
        for (tx in tileX(s.lon - dLon, zoom)..tileX(s.lon + dLon, zoom)) for (ty in tileY(s.lat + dLat, zoom)..tileY(s.lat - dLat, zoom)) {
            val tile = Tile(tx, ty, zoom.toByte(), 256)
            if (!map.supportsTile(tile)) continue
            val data = map.readMapData(tile) ?: continue
            for (w in data.ways) {
                val kind = w.tags.firstOrNull { it.key == "highway" }?.value ?: continue
                val big = kind in BIG
                if (!big && kind !in SMALL && !(kind == "service" && radius <= 2_500)) continue
                val rank = if (big) 0 else if (kind == "service") 2 else 1
                for (part in w.latLongs) {
                    val p = FloatArray(part.size * 2) { i ->
                        val q = part[i / 2]; val at = Spot(q.latitude, q.longitude)
                        if (i % 2 == 0) plane.x(at) else plane.y(at)
                    }
                    for (piece in cut(p, radius)) {
                        val l = Line(big, simplify(piece, tolerance))
                        // The same way can come back from two tiles.
                        found.putIfAbsent(l.pts.contentHashCode(), Triple(l, closest(l.pts), rank))
                    }
                }
            }
        }
        // Main roads first, then streets, then lanes inside a colony, nearest first, until the link has enough to carry.
        var points = 0
        return found.values.sortedWith(compareBy({ it.third }, { it.second })).takeWhile {
            points += it.first.pts.size / 2; points <= maxPoints
        }.map { it.first }
    }

    /** The nearest petrol pump and its name, straight across. Looks further out only when there is none close by. */
    fun pump(s: Spot): Pair<Spot, String?>? {
        val plane = Plane(s)
        for (radius in listOf(3_000, 12_000, 40_000)) {
            val dLat = radius / 111_320.0; val dLon = dLat / cos(s.lat * PI / 180)
            var best: Pair<Spot, String?>? = null; var least = radius.toFloat()
            fun look(tags: List<org.mapsforge.core.model.Tag>, lat: Double, lon: Double) {
                if (tags.none { it.key == "amenity" && it.value == "fuel" }) return
                val name = Pumps.name(tags.firstOrNull { it.key == "name" }?.value)
                val at = Spot(lat, lon); val d = kotlin.math.hypot(plane.x(at), plane.y(at))
                if (d < least && Pumps.petrol(name)) { least = d; best = at to name }
            }
            for (tx in tileX(s.lon - dLon, 14)..tileX(s.lon + dLon, 14)) for (ty in tileY(s.lat + dLat, 14)..tileY(s.lat - dLat, 14)) {
                val tile = Tile(tx, ty, 14, 256)
                if (!map.supportsTile(tile)) continue
                val data = map.readMapData(tile) ?: continue
                for (p in data.pois) look(p.tags, p.position.latitude, p.position.longitude)
                // Half of them are drawn as an area.
                for (w in data.ways) w.latLongs.firstOrNull()?.takeIf { it.isNotEmpty() }?.let { a -> look(w.tags, a.sumOf { it.latitude } / a.size, a.sumOf { it.longitude } / a.size) }
            }
            best?.let { return it }
        }
        return null
    }

    private fun closest(p: FloatArray): Float {
        var best = Float.MAX_VALUE
        for (i in 0 until p.size / 2 - 1) best = minOf(best, nearest(0f, 0f, p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3]).first)
        return best
    }

    /** Keeps the stretches that come inside the circle. */
    private fun cut(p: FloatArray, r: Float): List<FloatArray> {
        val out = ArrayList<FloatArray>(); val run = ArrayList<Float>()
        for (i in 0 until p.size / 2 - 1) {
            if (nearest(0f, 0f, p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3]).first <= r) {
                if (run.isEmpty()) { run.add(p[i * 2]); run.add(p[i * 2 + 1]) }
                run.add(p[i * 2 + 2]); run.add(p[i * 2 + 3])
            } else if (run.isNotEmpty()) { out.add(run.toFloatArray()); run.clear() }
        }
        if (run.isNotEmpty()) out.add(run.toFloatArray())
        return out
    }

    private fun tileX(lon: Double, zoom: Int) = floor((lon + 180) / 360 * (1 shl zoom)).toInt()
    private fun tileY(lat: Double, zoom: Int) = floor((1 - asinh(tan(lat * PI / 180)) / PI) / 2 * (1 shl zoom)).toInt()

    companion object {
        private val BIG = setOf("motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link", "secondary", "secondary_link", "tertiary", "tertiary_link")
        private val SMALL = setOf("residential", "unclassified", "living_street", "road")
    }
}

/** Offline routing with BRouter. [profile] sits beside lookups.dat. */
class Router(private val segments: File, private val profile: File) {
    class Failed(message: String) : Exception(message)

    fun route(from: Spot, to: Spot, other: Int = 0): Route {
        fun node(s: Spot, n: String) = OsmNodeNamed().apply {
            name = n; ilon = ((s.lon + 180) * 1e6 + 0.5).toInt(); ilat = ((s.lat + 90) * 1e6 + 0.5).toInt()
        }
        val context = RoutingContext().apply { localFunction = profile.path; setAlternativeIdx(other) }
        val engine = RoutingEngine(null, null, segments, mutableListOf(node(from, "from"), node(to, "to")), context)
        engine.quite = true
        engine.doRun(60_000)
        engine.errorMessage?.let { throw Failed(it) }
        val track = engine.foundTrack ?: throw Failed("no route")
        return Route(track.nodes.map { Spot(it.iLat / 1e6 - 90, it.iLon / 1e6 - 180) })
    }

    companion object {
        /** The 5 x 5 degree file that holds a spot, e.g. E70_N15.rd5 */
        fun tile(s: Spot): String {
            val lon = floor(s.lon / 5).toInt() * 5; val lat = floor(s.lat / 5).toInt() * 5
            return "${if (lon < 0) "W${-lon}" else "E$lon"}_${if (lat < 0) "S${-lat}" else "N$lat"}.rd5"
        }
    }
}
