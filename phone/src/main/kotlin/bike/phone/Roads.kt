package bike.phone

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import bike.shared.Road
import bike.shared.RoadPoint
import bike.shared.Spot
import bike.shared.KnownBump
import bike.shared.RoadMap
import bike.shared.metresBetween
import java.io.File
import java.util.concurrent.Executors

/** What the road felt like, second by second, one file for each ride. Kept on this phone only. Main thread only. */
object Roads {
    private class Felt(val at: Long, val v: FloatArray)          // at: since-boot ms
    private lateinit var dir: File
    private val fixes = ArrayDeque<Location>()
    private val waiting = ArrayDeque<Felt>()
    private val unsaved = StringBuilder()
    private var savedAt = 0L

    /** All kept rides together. Null until worked out. */
    var map: RoadMap? = null; private set
    private var real: RoadMap? = null          // without the demo rides; only these may warn
    private val builder = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** After every ride kept or deleted; the ride going on now is not in it. */
    fun build() {
        val now = Rides.now?.start; val byHand = marks; val demo = Demo.ids
        builder.execute {
            val r: RoadMap; val m = try {
                val hand = byHand.mapNotNull(RoadMap::mark)
                val files = dir.listFiles { f -> f.name.endsWith(".csv") && f.name != "$now.csv" }.orEmpty().sortedBy { it.name }
                val own = files.filter { f -> f.name.removeSuffix(".csv").toLongOrNull() !in demo }
                r = RoadMap.of(own.map(::read)).with(hand)
                if (demo.isEmpty()) r else RoadMap.of(files.map(::read)).with(hand)
            } catch (e: Exception) { main.post { Events.add("road_error", "error" to e.toString()) }; return@execute }
            main.post { map = m; real = r; warned = null; Events.add("road_map", "km" to "%.1f".format(java.util.Locale.US, m.metres / 1_000), "bumps" to m.bumps.size) }
        }
    }

    private var warned: KnownBump? = null
    private var lately: KnownBump? = null; private var latelyAt = 0L

    /** Is a bump we know coming up? Asked once a second; [l] is moved on to where we must be by now. */
    fun warn(l: Location?): Boolean {
        val m = real ?: return false
        val age = if (l == null) 0L else SystemClock.elapsedRealtime() - l.elapsedRealtimeNanos / 1_000_000
        val next = if (m.bumps.isEmpty() || l == null || !l.hasBearing() || !l.hasSpeed() || l.accuracy > 25 || age > 3_000) null
            else m.ahead(Spot(l.latitude, l.longitude), l.bearing, l.speed * 3.6f, warned)?.takeIf { it.second > l.speed * age / 1_000 }
        if (next != null && next.first !== warned) {
            lately = next.first; latelyAt = SystemClock.elapsedRealtime()
            Events.add("bump_warning", "metres" to Math.round(next.second), "kmh" to Math.round(l!!.speed * 3.6f), "times" to next.first.times)
        }
        warned = next?.first
        return next != null
    }

    // ---- places marked with the watch's button

    private lateinit var marksFile: File
    private var marks = emptyList<List<Spot>>()
    val marked get() = marks.size
    private fun saveMarks() { marksFile.writeText(marks.joinToString("\n") { t -> t.joinToString(" ") { "${it.lat},${it.lon}" } }); build() }

    /** The press comes after the hole, so the mark goes where we were a moment ago. False when we are not riding. */
    fun mark(): Boolean {
        val now = SystemClock.elapsedRealtime()
        fun Location.age() = now - elapsedRealtimeNanos / 1_000_000
        if (fixes.isEmpty() || fixes.last().age() > 5_000 || fixes.last().speed < 1.5f) return false
        val trail = fixes.filter { it.age() in 1_500..45_000 && it.accuracy <= 25 }.map { Spot(it.latitude, it.longitude) }
        if (RoadMap.mark(trail) == null) return false
        marks = marks + listOf(trail); saveMarks()
        Events.add("marked", "count" to marks.size)
        return true
    }
    fun unmark() { marks = marks.dropLast(1); saveMarks() }

    fun init(c: Context) { marksFile = File(c.filesDir, "marks.txt")
        marks = if (marksFile.exists()) marksFile.readLines().map { l -> l.split(' ').mapNotNull { p -> p.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 }?.let { Spot(it[0], it[1]) } } }.filter { it.isNotEmpty() } else emptyList()
        dir = File(c.filesDir, "roads").apply { mkdirs() } }
    private fun file(start: Long) = File(dir, "$start.csv")

    fun fix(l: Location) { fixes.addLast(l); while (fixes.size > 60) fixes.removeFirst() }

    /** From the watch's reply: how long ago each second's hardest moment was. */
    fun felt(s: String) {
        val now = SystemClock.elapsedRealtime()
        for ((ago, v) in Road.unpack(s)) if (ago < 60_000) waiting.addLast(Felt(now - ago, v))
        while (waiting.size > 120) waiting.removeFirst()
    }

    /** Once a second. Waits a little so that there is a position on both sides of the moment. */
    fun tick() {
        val now = SystemClock.elapsedRealtime()
        val ride = Rides.now
        while (waiting.isNotEmpty() && now - waiting.first().at > 3_000) {
            val f = waiting.removeFirst()
            if (ride != null) place(f, now)?.let {
                unsaved.append(it.line())
                // Was the warning right? For tuning.
                val b = lately
                if (b != null && it.hit >= Road.LEAST_HIT && now - latelyAt < 30_000 && metresBetween(b.spot, it.spot) < 25) { lately = null; Events.add("bump_felt", "hit" to it.hit) }
            }
        }
        if (ride != null && unsaved.isNotEmpty() && now - savedAt > 30_000) save(ride.start)
    }

    private fun place(f: Felt, now: Long): RoadPoint? {
        fun Location.ms() = elapsedRealtimeNanos / 1_000_000
        val b = fixes.firstOrNull { it.ms() >= f.at } ?: return null
        val a = fixes.lastOrNull { it.ms() < f.at } ?: return null
        val gap = b.ms() - a.ms()
        if (gap > 4_000) return null
        val k = (f.at - a.ms()).toDouble() / gap
        val speed = if (a.hasSpeed() && b.hasSpeed()) a.speed + (b.speed - a.speed) * k.toFloat() else a.distanceTo(b) * 1000 / gap
        if (speed < 2.8f) return null          // under 10 km/h it is feet and kerbs, not road
        return RoadPoint(System.currentTimeMillis() - (now - f.at), Spot(a.latitude + (b.latitude - a.latitude) * k, a.longitude + (b.longitude - a.longitude) * k), speed * 3.6f, f.v[0], f.v[1], f.v[2])
    }

    fun write(start: Long, s: String) = file(start).writeText(s)

    private fun save(start: Long) {
        savedAt = SystemClock.elapsedRealtime()
        try { file(start).appendText(unsaved.toString()) } catch (e: Exception) { Events.add("road_error", "error" to e.toString()) }
        unsaved.clear()
    }

    /** The ride is over, or was too short to keep. */
    fun finish(start: Long, kept: Boolean) {
        if (kept && unsaved.isNotEmpty()) save(start)
        unsaved.clear(); waiting.clear()
        if (!kept) delete(start)
    }
    fun delete(start: Long) { file(start).delete() }

    private fun read(f: File) = f.readLines().mapNotNull(RoadPoint::of)
    fun of(t: Trip): List<RoadPoint> = file(t.start).takeIf { it.exists() }?.let(::read).orEmpty()
}
