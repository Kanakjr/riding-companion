package bike.phone

import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import bike.shared.MapsLink
import bike.shared.Spot
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Somewhere to ride to. [ask] is what Google Maps is given when there is no exact spot. */
data class Place(val name: String, val note: String = "", val spot: Spot? = null, val ask: String? = null, val at: Long = 0) {
    fun json(): JSONObject = JSONObject().put("name", name).put("note", note).put("at", at)
        .apply { spot?.let { put("lat", it.lat); put("lon", it.lon) }; ask?.let { put("ask", it) } }

    companion object {
        fun of(j: JSONObject) = Place(j.getString("name"), j.optString("note"),
            if (j.has("lat")) Spot(j.getDouble("lat"), j.getDouble("lon")) else null,
            if (j.has("ask")) j.getString("ask") else null, j.optLong("at"))
    }
}

/** Saved and recent places. They stay in this phone's own storage. */
object Places {
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("places", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    var shared: Place? = null
    var reading = false; private set

    fun init(c: Context) { app = c.applicationContext }

    fun saved(key: String): Place? = prefs.getString(key, null)?.let { Place.of(JSONObject(it)) }
    fun save(key: String, p: Place?) = prefs.edit().apply { if (p == null) remove(key) else putString(key, p.json().toString()) }.apply()

    fun recent(): List<Place> = JSONArray(prefs.getString("recent", "[]")).let { a -> List(a.length()) { Place.of(a.getJSONObject(it)) } }
    private fun used(p: Place) {
        val list = listOf(p.copy(at = System.currentTimeMillis())) + recent().filter { it.name != p.name }
        prefs.edit().putString("recent", JSONArray(list.take(8).map { it.json() }).toString()).apply()
    }

    // Spots saved with the button on the display, newest first.
    fun spots(): List<Place> = JSONArray(prefs.getString("spots", "[]")).let { a -> List(a.length()) { Place.of(a.getJSONObject(it)) } }
    private fun keep(l: List<Place>) = prefs.edit().putString("spots", JSONArray(l.map { it.json() }).toString()).apply()
    fun addSpot(s: Spot) { val now = System.currentTimeMillis()
        keep(listOf(Place(java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(now)), "Saved on the bike", s, at = now)) + spots()) }
    fun renameSpot(at: Long, name: String) = keep(spots().map { if (it.at == at) it.copy(name = name) else it })
    fun dropSpot(at: Long) = keep(spots().filter { it.at != at })

    /** Hands the ride to Google Maps, which gives the turns. */
    fun start(c: Context, p: Place): Boolean {
        val to = p.ask ?: p.spot?.let { "${it.lat},${it.lon}" } ?: return false
        used(p)
        Ride.launched(p)
        return maps(c, "google.navigation:q=" + Uri.encode(to) + "&mode=l")   // l is two-wheeler
    }

    fun search(c: Context, words: String?) = maps(c, "geo:0,0?q=" + Uri.encode(words ?: ""))

    fun openMaps(c: Context): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(MapsListener.MAPS) ?: return false
        c.startActivity(i); return true
    }

    private fun maps(c: Context, uri: String) = try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(MapsListener.MAPS)); true
    } catch (e: android.content.ActivityNotFoundException) { false }

    /** A place shared from Google Maps: a name and a short link. Only Google's own addresses are opened. */
    fun read(text: String, done: (Place?) -> Unit) {
        reading = true
        thread {
            val p = try { resolve(text) } catch (e: Exception) { main.post { Events.add("share_error", "error" to e.javaClass.simpleName) }; null }
            main.post { reading = false; shared = p; done(p) }
        }
    }

    private fun resolve(text: String): Place? {
        var url = MapsLink.url(text)
        var hops = 0
        var spot = url?.let(MapsLink::spot)
        while (url != null && spot == null && hops++ < 5 && MapsLink.trusted(url)) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 8_000; c.readTimeout = 8_000
            val next = try { if (c.responseCode in 300..399) c.getHeaderField("Location") else null } finally { c.disconnect() }
            url = next?.let { URL(URL(url), it).toString() } ?: break
            spot = MapsLink.spot(url)
        }
        val u = url?.let(Uri::parse)
        val asked = u?.takeIf { it.isHierarchical }?.let { it.getQueryParameter("q") ?: it.getQueryParameter("destination") }
        val inPath = u?.pathSegments?.let { s -> s.getOrNull(s.indexOf("place") + 1).takeIf { "place" in s } }?.replace('+', ' ')
        val words = asked?.takeIf { MapsLink.spot("geo:$it") == null } ?: inPath
        val name = MapsLink.name(text) ?: words?.substringBefore(',') ?: if (spot != null) "Shared place" else return null
        if (spot == null && words != null) spot = find(words)
        return Place(name.take(60), "Shared from Google Maps", spot, words ?: if (spot == null) name else null)
    }

    /** Only for a place the person shared from Google Maps, so Google already knows it. */
    @Suppress("DEPRECATION")
    private fun find(words: String): Spot? = try {
        Geocoder(app).getFromLocationName(words, 1)?.firstOrNull()?.let { Spot(it.latitude, it.longitude) }
    } catch (e: Exception) { null }
}
