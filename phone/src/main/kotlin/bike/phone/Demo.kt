package bike.phone

import android.content.Context
import bike.shared.RoadPoint
import bike.shared.Route
import bike.shared.Spot
import java.util.Calendar
import java.util.Random

/**
 * Made-up rides for showing the app to someone: real streets between landmarks in Mumbai, invented speeds and bumps.
 * They are listed by their start time, so they can be taken out again and never cause a warning on a real ride.
 */
object Demo {
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("demo", Context.MODE_PRIVATE)
    fun init(c: Context) { app = c.applicationContext }

    val ids: Set<Long> get() = prefs.getStringSet("ids", null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    val on get() = ids.isNotEmpty()
    var busy = false; private set

    private class Plan(val name: String, val from: Spot, val to: Spot, val daysAgo: Int, val hour: Int, val minute: Int, val seed: Long)
    private val gateway = Spot(18.9225, 72.8332); private val hajiAli = Spot(18.9800, 72.8120)
    private val station = Spot(18.9400, 72.8350); private val chowpatty = Spot(18.9550, 72.8130)
    private val plans = listOf(Plan("To Haji Ali", gateway, hajiAli, 1, 9, 12, 1), Plan("To the station", hajiAli, station, 1, 18, 41, 2),
        Plan("To the beach", station, chowpatty, 3, 10, 5, 3))

    fun add(done: (Int) -> Unit) {
        if (busy || on) return
        busy = true
        next(0, ArrayList(), done)
    }

    private fun next(i: Int, made: ArrayList<Long>, done: (Int) -> Unit) {
        val p = plans.getOrNull(i)
        if (p == null) {
            busy = false
            prefs.edit().putStringSet("ids", made.map { it.toString() }.toSet()).apply()
            Rides.reload(); Events.add("demo", "rides" to made.size); return done(made.size)
        }
        Maps.route(p.from, p.to) { r, _ -> if (r != null) { made.add(ride(p, r)) }; next(i + 1, made, done) }
    }

    private fun ride(p: Plan, r: Route): Long {
        val start = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -p.daysAgo); set(Calendar.HOUR_OF_DAY, p.hour); set(Calendar.MINUTE, p.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val road = Random(p.seed); val day = Random(start)
        val kinds = List((r.length / 350).toInt() + 2) { floatArrayOf(0.45f, 0.5f, 0.6f, 0.85f, 0.95f, 1.7f)[road.nextInt(6)] }
        val holes = ArrayList<Double>(); var h = 300 + road.nextInt(500).toDouble()
        while (h < r.length - 150) { holes.add(h); h += 500 + road.nextInt(1_300) }

        val out = StringBuilder(); var m = 0.0; var t = start; var pace = 15.0; var want = 36.0; var hole = 0
        while (m < r.length) {
            if (day.nextInt(14) == 0) want = 18.0 + day.nextInt(32)
            pace += (want - pace) * 0.18
            val rough = kinds[(m / 350).toInt()] * (0.88f + day.nextFloat() * 0.24f) * Math.sqrt(pace / 30).toFloat()
            var hit = rough * (2.1f + day.nextFloat() * 0.8f)
            if (hole < holes.size && m >= holes[hole]) { hole++; hit = 12 + day.nextFloat() * 5 }
            out.append(RoadPoint(t, r.spot(m), pace.toFloat(), rough, hit, 5f).line())
            m += pace / 3.6; t += 1_000
        }
        val trip = Trip(start, p.name).apply {
            end = t; metres = r.length; turns = 4 + (r.length / 900).toInt()
            var s = 0.0; while (s < r.length) { track.add(r.spot(s)); s += 20 }
            for (n in 0..minutes) heat.add(34 + 6.5 * (1 - Math.exp(-n / 7.0)) + day.nextDouble() * 0.6)
        }
        Rides.write(trip); Roads.write(start, out.toString())
        return start
    }

    /** A street and a clear turn on it for the demo turn: the route, metres to the turn, and whether it goes right. */
    fun turn(done: (Route?, Double, Boolean) -> Unit) = Maps.route(gateway, hajiAli) { r, _ ->
        if (r == null) return@route done(null, 0.0, true)
        var m = 700.0
        while (m < r.length - 300) {
            val bend = (course(r, m + 8, m + 45) - course(r, m - 45, m - 8) + 540) % 360 - 180
            if (Math.abs(bend) in 65f..115f) return@route done(r, m, bend > 0)
            m += 8
        }
        done(null, 0.0, true)
    }

    fun course(r: Route, from: Double, to: Double): Float {
        val a = r.spot(from); val b = r.spot(to); val p = bike.shared.Plane(a)
        return Math.toDegrees(Math.atan2(p.x(b).toDouble(), -p.y(b).toDouble())).toFloat()
    }

    fun remove() {
        for (id in ids) Rides.erase(id)
        prefs.edit().remove("ids").apply()
        Rides.reload()
    }
}
