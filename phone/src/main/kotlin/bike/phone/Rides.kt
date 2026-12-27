package bike.phone

import android.content.Context
import bike.shared.Spot
import bike.shared.metresBetween
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One ride, kept on this phone only. */
class Trip(val start: Long, var name: String) {
    var end = start; var metres = 0.0; var turns = 0
    val heat = ArrayList<Double>()                // one reading a minute
    val track = ArrayList<Spot>()
    val minutes get() = (end - start) / 60_000

    fun json(): JSONObject = JSONObject().put("start", start).put("name", name).put("end", end).put("metres", metres).put("turns", turns)
        .put("heat", JSONArray(heat)).put("track", JSONArray(track.flatMap { listOf(it.lat, it.lon) }))

    companion object {
        fun of(j: JSONObject) = Trip(j.getLong("start"), j.getString("name")).apply {
            end = j.getLong("end"); metres = j.getDouble("metres"); turns = j.getInt("turns")
            j.getJSONArray("heat").let { a -> for (i in 0 until a.length()) heat.add(a.getDouble(i)) }
            j.getJSONArray("track").let { a -> for (i in 0 until a.length() / 2) track.add(Spot(a.getDouble(i * 2), a.getDouble(i * 2 + 1))) }
        }
    }
}

object Rides {
    private lateinit var dir: File
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("rides", Context.MODE_PRIVATE)
    private var list: List<Trip>? = null
    var now: Trip? = null; private set
    private var savedAt = 0L
    private var heatAt = 0L

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        dir = File(app.filesDir, "rides").apply { mkdirs() }
        // A ride cut short by a crash or a flat phone is still a ride.
        File(dir, "now.json").let { f -> if (f.exists()) { load(f)?.let(::keep); f.delete() } }
        Roads.build()
    }

    private fun load(f: File) = try { Trip.of(JSONObject(f.readText())) } catch (e: Exception) { null }
    fun all() = list ?: (dir.listFiles { f -> f.name != "now.json" }?.mapNotNull(::load)?.sortedByDescending { it.start } ?: emptyList()).also { list = it }
    private fun keep(t: Trip) { Roads.finish(t.start, t.metres >= 300); if (t.metres >= 300) { File(dir, "${t.start}.json").writeText(t.json().toString()); list = null; Roads.build() } }
    fun delete(t: Trip) { Roads.delete(t.start); File(dir, "${t.start}.json").delete(); list = null; Roads.build() }

    fun reload() { list = null; Roads.build() }
    fun write(t: Trip) = File(dir, "${t.start}.json").writeText(t.json().toString())
    fun erase(start: Long) { Roads.delete(start); File(dir, "$start.json").delete() }

    fun begin(name: String?) {
        if (now == null) { now = Trip(System.currentTimeMillis(), name ?: "Ride"); savedAt = 0; heatAt = 0 } else if (name != null) now!!.name = name
    }

    fun moved(s: Spot) {
        val t = now ?: return
        val last = t.track.lastOrNull()
        val d = if (last == null) 0.0 else metresBetween(last, s)
        if (last != null && d < 15) return
        t.track.add(s); t.end = System.currentTimeMillis()
        if (d < 1_000) t.metres += d      // a longer gap is a lost signal, not a road ridden
        if (d < 1_000) prefs.edit().putFloat("fuel", (sinceFuel() * 1_000 + d).toFloat()).apply()
        if (t.end - savedAt > 60_000) { savedAt = t.end; File(dir, "now.json").writeText(t.json().toString()) }
    }

    fun heat(c: Double) { val n = System.currentTimeMillis(); if (now != null && n - heatAt >= 60_000) { heatAt = n; now!!.heat.add(c) } }
    fun turn() { now?.let { it.turns++ } }
    fun finish() { val t = now; now = null; t?.let(::keep); File(dir, "now.json").delete() }

    fun sinceFuel() = prefs.getFloat("fuel", 0f) / 1_000.0
    fun filledUp() = prefs.edit().putFloat("fuel", 0f).apply()
}
