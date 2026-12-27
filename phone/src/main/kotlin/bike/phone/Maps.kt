package bike.phone

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import bike.maps.Roads
import bike.maps.Router
import bike.shared.Line
import bike.shared.Route
import bike.shared.Spot
import bike.shared.metresBetween
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.floor

/** Saved maps and road data. Downloads are the only thing this app fetches for itself. */
object Maps {
    class Region(val file: String, val name: String, val states: String, val mb: Int,
                 val south: Double, val west: Double, val north: Double, val east: Double, val folder: String = "asia/india") {
        val url get() = "https://download.mapsforge.org/maps/v5/$folder/$file"
        fun holds(s: Spot) = s.lat in south..north && s.lon in west..east
    }

    /** Any map from download.mapsforge.org/maps/v5 can be added: file, two names to show, size in MB, its box, and its folder there. */
    val regions = listOf(
        Region("western-zone.map", "Western India", "Maharashtra, Goa, Gujarat", 203, 14.29, 67.57, 24.82, 81.01),
        Region("southern-zone.map", "Southern India", "Karnataka, Kerala, Tamil Nadu, Andhra, Telangana", 520, 5.84, 70.11, 20.02, 95.61),
        Region("central-zone.map", "Central India", "Madhya Pradesh, Chhattisgarh, Uttar Pradesh", 316, 17.67, 73.91, 31.59, 84.75),
        Region("northern-zone.map", "Northern India", "Delhi, Punjab, Rajasthan, Himachal, Kashmir", 208, 22.95, 69.34, 35.83, 79.59),
        Region("eastern-zone.map", "Eastern India", "West Bengal, Bihar, Odisha, Jharkhand", 212, 17.68, 81.27, 27.63, 90.02),
        Region("north-eastern-zone.map", "North-East India", "Assam, Meghalaya, Sikkim and around", 117, 21.83, 87.91, 29.53, 97.52))

    class Progress(val done: Long, val total: Long, val waiting: Boolean, val failed: Boolean)

    private lateinit var app: Context
    private lateinit var dir: File
    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor()    // the map reader is not thread safe
    private val router = Executors.newSingleThreadExecutor()
    private val open = HashMap<String, Roads>()                 // reader thread only
    private val prefs get() = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val manager get() = app.getSystemService(DownloadManager::class.java)
    val progress = HashMap<String, Progress>()

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        dir = (app.getExternalFilesDir("maps") ?: File(app.filesDir, "maps")).apply { mkdirs() }
        val rules = File(app.filesDir, "brouter").apply { mkdirs() }
        for (n in listOf("moto.brf", "lookups.dat")) app.assets.open("brouter/$n").use { i -> File(rules, n).outputStream().use { i.copyTo(it) } }
    }

    private fun file(name: String) = File(dir, name)
    fun have(name: String) = file(name).exists()
    fun any() = regions.any { have(it.file) }
    fun usedMb() = (dir.listFiles()?.sumOf { it.length() } ?: 0) / 1_000_000
    private fun freeMb() = StatFs(dir.path).availableBytes / 1_000_000

    /** The road files needed between two spots. */
    fun roadFiles(a: Spot, b: Spot): List<String> {
        fun steps(x: Double, y: Double) = (floor(minOf(x, y) / 5).toInt()..floor(maxOf(x, y) / 5).toInt()).map { it * 5 + 2.5 }
        return steps(a.lat, b.lat).flatMap { la -> steps(a.lon, b.lon).map { Router.tile(Spot(la, it)) } }
    }

    /** Returns a plain sentence when it cannot start. */
    fun get(r: Region, here: Spot?): String? {
        if (freeMb() < r.mb + 400) return "This phone has ${freeMb()} MB free. ${r.name} needs ${r.mb} MB and some room to spare."
        fetch(r.file, r.url, r.name)
        if (here != null) roads(listOf(Router.tile(here)))
        return null
    }

    fun roads(files: List<String>) = files.filter { !have(it) }.forEach { fetch(it, "https://brouter.de/brouter/segments4/$it", "Roads for the red line") }

    private fun fetch(name: String, url: String, title: String) {
        if (prefs.contains(name)) { if (progress[name]?.failed != true) return; stop(name) }
        file("$name.part").delete()
        val id = manager.enqueue(DownloadManager.Request(Uri.parse(url)).setTitle(title).setDescription("Bike companion")
            .setAllowedOverMetered(false).setAllowedOverRoaming(false)
            .setDestinationUri(Uri.fromFile(file("$name.part"))))
        prefs.edit().putLong(name, id).apply()
        Events.add("map_get", "file" to name)
        poll()
    }

    fun stop(name: String) {
        val id = prefs.getLong(name, -1)
        prefs.edit().remove(name).apply(); progress.remove(name)
        if (id >= 0) manager.remove(id)
    }

    fun delete(name: String) = reader.execute { open.remove(name)?.close(); file(name).delete() }

    /** Follows the downloads and puts finished files in place. */
    fun poll() {
        for ((name, v) in prefs.all) {
            val id = v as Long
            manager.query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (c == null || !c.moveToFirst()) { prefs.edit().remove(name).apply(); progress.remove(name); return@use }
                fun n(col: String) = c.getLong(c.getColumnIndexOrThrow(col))
                val status = n(DownloadManager.COLUMN_STATUS).toInt()
                val done = n(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR); val total = n(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                progress[name] = Progress(done, total, status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_PAUSED, status == DownloadManager.STATUS_FAILED)
                if (status == DownloadManager.STATUS_SUCCESSFUL) { prefs.edit().remove(name).apply(); finish(name, total) }
            }
        }
    }

    private fun finish(name: String, total: Long) = reader.execute {
        val part = file("$name.part")
        val good = part.length() > 0 && (total <= 0 || part.length() == total) &&
            (!name.endsWith(".map") || try { Roads(part).close(); true } catch (e: Exception) { false })
        if (good) { open.remove(name)?.close(); file(name).delete(); part.renameTo(file(name)) } else part.delete()
        main.post { progress.remove(name); Events.add("map_done", "file" to name, "ok" to good); Ride.mapsChanged() }
    }

    /** Streets around a spot from whichever saved map knows most there; empty when none does. */
    fun streets(s: Spot, radius: Float, max: Int, done: (List<Line>) -> Unit) = reader.execute {
        val best = regions.filter { it.holds(s) && have(it.file) }.map { r ->
            try { open.getOrPut(r.file) { Roads(file(r.file)) }.around(s, radius, max) } catch (e: Exception) {
                main.post { Events.add("map_error", "file" to r.file, "error" to e.toString()) }; emptyList()
            }
        }.maxByOrNull { it.size }.orEmpty()
        main.post { done(best) }
    }

    /** The nearest petrol pump, and whether there was a map to look in. */
    fun pump(s: Spot, done: (Pair<Spot, String?>?, Boolean) -> Unit) = reader.execute {
        val maps = regions.filter { it.holds(s) && have(it.file) }
        val best = maps.mapNotNull { r ->
            try { open.getOrPut(r.file) { Roads(file(r.file)) }.pump(s) } catch (e: Exception) {
                main.post { Events.add("map_error", "file" to r.file, "error" to e.toString()) }; null
            }
        }.minByOrNull { metresBetween(s, it.first) }
        main.post { done(best, maps.isNotEmpty()) }
    }

    /** Our other ways there, best first. */
    fun others(from: Spot, to: Spot, done: (List<Route>) -> Unit) = router.execute {
        val r = Router(dir, File(app.filesDir, "brouter/moto.brf"))
        val list = (1..3).mapNotNull { try { r.route(from, to, it) } catch (e: Exception) { null } }
        main.post { Events.add("routes", "km" to list.joinToString { "%.1f".format(it.length / 1000) }); done(list) }
    }

    fun route(from: Spot, to: Spot, done: (Route?, String?) -> Unit) = router.execute {
        val t = System.currentTimeMillis()
        val r = try { Router(dir, File(app.filesDir, "brouter/moto.brf")).route(from, to) to null }
            catch (e: Router.Failed) { null to e.message } catch (e: Exception) { null to e.toString() }
        main.post {
            Events.add("route", "km" to r.first?.let { Math.round(it.length / 100) / 10.0 }, "ms" to System.currentTimeMillis() - t, "error" to r.second)
            done(r.first, r.second)
        }
    }
}
