package bike.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Looper
import android.os.SystemClock
import bike.dial.DialModel
import bike.shared.MapPack
import bike.shared.Msg
import bike.shared.Nav
import bike.shared.Plane
import bike.shared.Route
import bike.shared.Spot
import bike.shared.metresBetween
import bike.shared.simplify

/**
 * The ride as it is now: Google's turns, our own streets and red line, and what the watch is told.
 * Main thread only. Google always wins: the red line hides whenever it disagrees.
 */
object Ride {
    val dial = DialModel()                 // the phone's copy of the watch
    var dest: Place? = null; private set
    var route: Route? = null; private set
    var here: Location? = null; private set
    var visible = false; set(v) { field = v; if (::app.isInitialized) locate() }
    val riding get() = MapsListener.current != null
    var lineShown = false; private set

    private lateinit var app: Context
    private var launchedAt = 0L
    private var endedAt = 0L
    private var rate = 0                   // 0 off, -1 roughly, 1 every few seconds, 2 every second
    private var movedAt = 0L
    private var packing = false
    private var sentPack: MapPack? = null
    private var origin: Spot? = null
    private var packRoute: Route? = null
    private var packStart = 0.0
    private var packAt = 0L
    private var resent = 0
    private var bare = false               // no streets saved around here
    private var routing = false
    private var routedAt = 0L
    private var offCount = 0
    private var nextId = (System.currentTimeMillis() / 1000 % 1_000_000).toInt()

    private val prefs get() = app.getSharedPreferences("bridge", Context.MODE_PRIVATE)
    var view: String get() = prefs.getString("view", "auto")!!; set(v) { prefs.edit().putString("view", v).apply(); sendConfig() }
    var arrowAt: Int get() = prefs.getInt("arrowAt", 300); set(v) { prefs.edit().putInt("arrowAt", v).apply(); sendConfig() }
    var warns: Boolean get() = prefs.getBoolean("warns", true); set(v) { prefs.edit().putBoolean("warns", v).apply() }
    var opens: Boolean get() = prefs.getBoolean("opens", true); set(v) { prefs.edit().putBoolean("opens", v).apply(); sendConfig() }

    var face: String get() = prefs.getString("face", bike.dial.Faces.STRIPES)!!; set(v) { prefs.edit().putString("face", v).apply(); sendConfig() }

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        dial.face = face
        Events.init(app); Places.init(app); Maps.init(app); Demo.init(app); Roads.init(app); Rides.init(app); Parked.init(app)
        // Android may restart us in the middle of a ride; keep going to the same place.
        prefs.getString("dest", null)?.let { Place.of(org.json.JSONObject(it)) }?.let {
            if (System.currentTimeMillis() - it.at < 4 * 3_600_000L) { launchedAt = SystemClock.elapsedRealtime(); dest = it }
        }
    }

    private fun tell(m: Msg) { dial.take(m); dial.changed(); BridgeService.instance?.out(m) }
    private fun sendConfig() = tell(Msg.of("cfg", "view" to view, "arrowAt" to arrowAt, "self" to opens, "face" to face))

    /** The watch has just linked and knows nothing. */
    fun hello() {
        sendConfig()
        MapsListener.current?.let { BridgeService.instance?.sendNav(it) }
        sentPack?.let { BridgeService.instance?.outMap(it.messages()); packAt = SystemClock.elapsedRealtime() }
        pose()
    }

    /** The watch says which map it holds; send ours again if a piece was lost. */
    fun watchMap(id: Int?) {
        held = id
        val p = sentPack ?: return
        val b = BridgeService.instance ?: return
        if (b.wantsMap && id != p.id && resent < 3 && b.mapLeft == 0 && SystemClock.elapsedRealtime() - packAt > 6_000) {
            packAt = SystemClock.elapsedRealtime(); resent++; b.outMap(p.messages())
        }
    }

    // ---- Google Maps

    fun launched(p: Place) { launchedAt = SystemClock.elapsedRealtime(); setDest(p) }

    private fun setDest(p: Place?) {
        prefs.edit().putString("dest", p?.copy(at = System.currentTimeMillis())?.json()?.toString()).apply()
        dest = p; route = null; offCount = 0; routedAt = 0; origin = null; if (p != null) findRoute()
    }

    /** A plan already worked out on the Route screen saves doing it twice. */
    fun plan(p: Place, r: Route?) { if (dest == p && r != null) { route = r; origin = null } }

    fun navigated(turned: Boolean) {
        if (way != null) stopWay()
        endedAt = 0
        val now = SystemClock.elapsedRealtime()
        // A ride started inside Google Maps itself has no destination we can know.
        if (Rides.now == null && dest != null && now - launchedAt > 10 * 60_000) setDest(null)
        // Google Maps in a car or a bus is not our ride.
        if (dest != null || BridgeService.instance?.near == true || Rides.now != null) Rides.begin(dest?.let { "To ${it.name}" })
        if (turned) Rides.turn()
        locate(); pose()
    }

    fun ended() { endedAt = SystemClock.elapsedRealtime(); pose() }

    fun end() {
        MapsListener.stop()
        MapsListener.current = null
        BridgeService.instance?.endNav()
        setDest(null); Rides.finish(); endedAt = 0
        locate(); pose()
    }

    // ---- where we are

    fun allowed() = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun always() = allowed() && app.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Does the watch feel an engine? Null from an older watch app. */
    var shaking: Boolean? = null

    /** Every second while riding, now and then while the bike is on or the app is open, otherwise off. */
    @SuppressLint("MissingPermission")
    fun locate() {
        if (!::app.isInitialized || !allowed()) return
        val moving = movedAt != 0L && SystemClock.elapsedRealtime() - movedAt < 120_000
        val bikeOn = BridgeService.instance?.let { it.linked && dial.plugged } == true
        val near = BridgeService.instance?.near == true
        // 2 on the move, 1 engine on, 0 off: a watch charging on a desk feels nothing and needs no position.
        val want = if (riding && (near || visible || dest != null) || moving && near || way != null || SystemClock.elapsedRealtime() < peekUntil) 2 else if (bikeOn && shaking != false) 1 else if (visible) -1 else 0
        if (want == rate) return
        val m = app.getSystemService(LocationManager::class.java)
        m.removeUpdates(listener)
        rate = want
        if (want == 0) return
        val provider = if (LocationManager.FUSED_PROVIDER in m.allProviders) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
        if (here == null) m.getLastKnownLocation(provider)?.let { here = it }
        val request = LocationRequest.Builder(if (want == 2) 1_000L else if (want == 1) 3_000L else 5_000L)
            .setQuality(if (want > 0) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY).build()
        try { m.requestLocationUpdates(provider, request, app.mainExecutor, listener) } catch (e: Exception) {
            rate = 0; Events.add("location_error", "error" to e.toString())
        }
    }

    private var pace = 0f
    private var paceAt = -60_000L

    /** For the pulse on the watch; null when we do not know. */
    fun kmh(): Int? = if (SystemClock.elapsedRealtime() - paceAt < 12_000) Math.round(pace * 3.6f) else null

    /** A known bump is close, on our road and in our direction. */
    fun bump() = (SystemClock.elapsedRealtime() < showBumpUntil || warns && rate == 2 && Roads.warn(here)).also { dial.bump(it) }
    var showBumpUntil = 0L                 // for the test turn

    private val listener = LocationListener { if (!replaying) fix(it) }
    var replaying = false                  // an emulator riding a saved ride; its own GPS sits in California

    fun fix(l: Location) {
        val before = here
        here = l
        if (l.hasAccuracy() && l.accuracy > 50) return
        val speed = when {
            l.hasSpeed() -> l.speed
            // A rough position that jumps about indoors is not a ride.
            before != null && l.time > before.time && before.distanceTo(l) > before.accuracy + l.accuracy -> before.distanceTo(l) * 1000 / (l.time - before.time)
            else -> 0f
        }
        Roads.fix(l)
        pace = speed; paceAt = SystemClock.elapsedRealtime()
        if (speed > 2 && l.hasBearing()) { course = l.bearing; courseAt = paceAt }
        if (speed > 3) { movedAt = SystemClock.elapsedRealtime(); locate() }
        if (Rides.now == null && speed > 5 && rate == 2 && BridgeService.instance?.near == true) Rides.begin(null)
        if (Rides.now != null && (speed > 1 || riding)) Rides.moved(spot(l))
        follow(l)
    }

    private fun spot(l: Location) = Spot(l.latitude, l.longitude)
    val at get() = here?.let(::spot)

    // ---- the watch's button

    private var course = 0f; private var courseAt = -600_000L
    private var peekUntil = 0L

    fun button(what: String?) {
        Events.add("button", "what" to what)
        when (what) {
            "peek" -> { peekUntil = SystemClock.elapsedRealtime() + if (riding || demoing) 8_000 else 22_000; locate(); cards() }
            "do:pump" -> Cards.pump.let { p -> if (p == null) said(false, "No pump", if (Cards.noMap) "No map here" else "None found yet") else guide(p, "pump") }
            "do:home" -> Places.saved("home").let { p -> if (p?.spot == null) said(false, "No home", "Not set yet") else guide(p, "home") }
            "do:music" -> if (Cards.next(app)) main.postDelayed({ cards() }, 600) else said(false, "No music", "Play one first")
            "do:spot" -> fresh(20).let { l -> if (l == null || l.hasAccuracy() && l.accuracy > 60) said(false, "No GPS yet", "Try again") else { Places.addSpot(spot(l)); said(true, "Saved", "On your phone") } }
            "stop" -> stopWay()
            "mark" -> if (Roads.mark()) said(true, "Marked", "I'll warn you") else said(false, "Not riding", "Ride first")
        }
    }

    private fun far(m: Double) = if (m < 950) "${Math.round(m / 10) * 10} m" else if (m < 99_500) "%.1f km".format(java.util.Locale.US, m / 1000) else "${Math.round(m / 1000)} km"

    private fun said(ok: Boolean, s: String, more: String) { BridgeService.instance?.out(Msg.of("said", "s" to s, "more" to more, "ok" to ok)) }

    private fun fresh(seconds: Int) = here?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < seconds * 1_000_000_000L }

    /** Which way to look from the saddle; null when we cannot know. After a few minutes still, the bike may have been turned. */
    private fun side(l: Location, to: Spot): Int? {
        val t = Location("").apply { latitude = to.lat; longitude = to.lon }
        return if (SystemClock.elapsedRealtime() - courseAt < 120_000 && l.distanceTo(t) > 60) Math.round((l.bearingTo(t) - course + 720) % 360) else null
    }

    /** The cards of the main screen: always the same four, in the same order, so each keeps its colour and its place. */
    private fun homeCards() {
        fun row(kind: String, big: String, sub: String, n: Any? = null) = listOf(kind, big, sub).joinToString("|") { it.replace('|', '/') } + "|${n ?: ""}"
        fun to(kind: String, p: Place, l: Location) = row(kind, far(metresBetween(spot(l), p.spot!!)), p.name, side(l, p.spot))
        val l = fresh(60)
        if (l != null) Cards.lookForPump(spot(l)) { if (SystemClock.elapsedRealtime() < peekUntil && !riding) homeCards() }
        val pump = Cards.pump; val home = Places.saved("home")
        val song = Cards.song(app)
        val list = listOf(
            if (l == null) row("pump", "Pump", "Finding you") else if (pump != null) to("pump", pump, l) else row("pump", "Pump", if (Cards.noMap) "No map here" else "Looking"),
            if (home?.spot == null) row("home", "Home", "Set it on the phone") else if (l == null) row("home", "Home", "Finding you") else to("home", home, l),
            if (song == null) row("music", "Music", "Nothing playing") else row("music", song.title, if (song.playing) song.artist else "Paused", if (song.playing) 1 else 0),
            row("spot", "Save", "this spot"))
        BridgeService.instance?.out(Msg.of("cards", "home" to true, "n" to list.size, *list.mapIndexed { i, s -> "c$i" to s }.toTypedArray()))
    }

    // ---- the way to a pump or home on our own map, without Google. It shows the road, it does not call the turns.

    var way: Place? = null; private set
    private var wayKind = ""; private var waySince = 0L
    /** Where our own route goes. */
    private val goal get() = if (riding) dest?.spot else way?.spot ?: dest?.spot

    private fun guide(p: Place, kind: String) {
        way = p; wayKind = kind; waySince = SystemClock.elapsedRealtime()
        Events.add("way", "kind" to kind)
        route = null; origin = null; offCount = 0; routedAt = 0; locate(); findRoute(); wayTick()
    }

    fun stopWay() {
        if (way == null) return
        way = null; route = null; origin = null; routedAt = 0
        Events.add("way_end"); tell(Msg("wayend")); if (dest != null) findRoute(); here?.let(::follow)
    }

    private fun wayTick() {
        val p = way ?: return
        val now = SystemClock.elapsedRealtime()
        if (riding || BridgeService.instance?.near != true || now - waySince > 2 * 3_600_000L) return stopWay()
        val l = fresh(20)
        if (l == null) return tell(Msg.of("way", "kind" to wayKind, "name" to "Finding you", "big" to p.name))
        val straight = metresBetween(spot(l), p.spot!!)
        if (straight < 50) { said(true, if (wayKind == "home") "Home" else "Here", if (wayKind == "home") "You made it" else p.name); return stopWay() }
        val r = route; val at = place
        val left = if (r != null && at != null && at.off < 250) maxOf(r.length - at.done, straight) else straight
        tell(Msg.of("way", "kind" to wayKind, "name" to p.name, "big" to far(left), "dir" to side(l, p.spot)))
    }

    private fun cards() {
        if (!riding && !demoing) return homeCards()
        val list = ArrayList<String>()
        if (demoing) list.add("go|2.4 km|to go|")
        if (riding) MapsListener.left?.let { list.add("go|${far(it.toDouble())}|${MapsListener.arrive?.let { a -> "Arrive $a" } ?: "to go"}|") }
        val l = here?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 60_000_000_000 }; val home = Places.saved("home")?.spot
        if (l != null && home != null) {
            val to = Location("home").apply { latitude = home.lat; longitude = home.lon }
            // Which way we face is only known from riding; after a few minutes still, the bike may have been turned.
            val dir = if (SystemClock.elapsedRealtime() - courseAt < 120_000 && l.distanceTo(to) > 60) Math.round((l.bearingTo(to) - course + 720) % 360).toString() else ""
            list.add("home|${far(l.distanceTo(to).toDouble())}|Home, straight|$dir")
        }
        Rides.now?.let { list.add("ride|${far(it.metres)}|${it.minutes} min ride|") }
        list.add("fuel|${Math.round(Rides.sinceFuel())} km|since fuel|")
        BridgeService.instance?.out(Msg.of("cards", "n" to list.size, *list.mapIndexed { i, s -> "c$i" to s }.toTypedArray()))
    }

    // ---- a made-up turn on real streets, to show the display to someone

    var demoing = false; private set
    private val main = android.os.Handler(Looper.getMainLooper())
    private var held: Int? = null          // the map the watch says it has

    /** False when there is no map to show it on. [ended] is called once, at the end. */
    fun demo(ended: (Boolean) -> Unit) {
        if (demoing) return
        demoing = true
        Demo.turn { r, at, right ->
            if (r == null || Maps.regions.none { Maps.have(it.file) }) { demoing = false; return@turn ended(false) }
            val mid = r.spot(at - 300)
            Maps.streets(mid, 1_200f, 1_500) { lines ->
                if (lines.isEmpty()) { demoing = false; return@streets ended(false) }
                val plane = Plane(mid); val (spots, start) = r.slice(at - 900, at + 900)
                val p = MapPack(++nextId, lines, simplify(FloatArray(spots.size * 2) { if (it % 2 == 0) plane.x(spots[it / 2]) else plane.y(spots[it / 2]) }, 3f))
                sentPack = p; packAt = SystemClock.elapsedRealtime(); resent = 0; dial.pack = p
                BridgeService.instance?.outMap(p.messages())
                demoStep(r, at, right, p, plane, start, 620.0, SystemClock.elapsedRealtime(), ended)
            }
        }
    }

    private fun demoStep(r: Route, at: Double, right: Boolean, p: MapPack, plane: Plane, start: Double, left: Double, since: Long, ended: (Boolean) -> Unit) {
        val b = BridgeService.instance
        if (left < 5 || riding || b == null) {
            demoing = false; origin = null; sentPack = null
            if (!riding) b?.endNav()
            tell(Msg("mapend")); here?.let(::follow)
            return ended(true)
        }
        // The map takes a few seconds to cross; do not start without it.
        val wait = b.linked && b.wantsMap && held != p.id && SystemClock.elapsedRealtime() - since < 12_000
        if (!wait) {
            val s = r.spot(at - left); val shown = (left / 10).toInt() * 10
            b.sendNav(mapOf("id" to "test${System.currentTimeMillis()}", "arrow" to if (right) "right" else "left", "distance" to "$shown m", "road" to "Demo Road"))
            tell(Msg.of("pos", "map" to p.id, "x" to Math.round(plane.x(s)), "y" to Math.round(plane.y(s)), "h" to Math.round((Demo.course(r, at - left - 6, at - left + 6) + 360) % 360),
                "rd" to Math.round(at - left - start).coerceAtLeast(0), "line" to true))
            if (left in 430.0..444.0) showBumpUntil = SystemClock.elapsedRealtime() + 4_000
        }
        main.postDelayed({ demoStep(r, at, right, p, plane, start, if (wait) left else left - 14, since, ended) }, 1_000)
    }

    private fun findRoute() {
        val from = at; val to = goal
        if (from == null || to == null || routing) return
        if (Maps.roadFiles(from, to).any { !Maps.have(it) }) return
        routing = true; routedAt = SystemClock.elapsedRealtime()
        Maps.route(from, to) { r, _ ->
            routing = false
            if (goal != to) findRoute()        // changed our mind meanwhile
            else if (r != null) { route = r; offCount = 0; origin = null; here?.let(::follow) }
        }
    }

    fun mapsChanged() { Cards.forget(); bare = false; origin = null; findRoute(); here?.let(::follow) }

    private var place: Route.Place? = null
    private var lineFits = false
    private var lineCount = 0
    private var proven: Route? = null          // the route whose turn matched Google's
    private var triedAt = -60_000L

    /** Still on the lanes between the door and the first road of the route. */
    private fun joining(p: Route.Place) = p.done < 30 && p.off < 250

    /** The same way as Google's: about as long, with the next turn in the same place. */
    private fun same(r: Route, done: Double): Boolean {
        val n = MapsListener.current
        return Route.agrees(r.length - done, MapsListener.left?.toDouble()) && r.turns(done, Nav.metres(n?.get("distance")), n?.get("arrow")) != false
    }

    private fun tryOthers(r: Route) {
        val from = at ?: return; val to = dest?.spot ?: return
        triedAt = SystemClock.elapsedRealtime()
        Maps.others(from, to) { list ->
            if (route !== r) return@others
            list.firstOrNull { same(it, it.locate(from).done) }?.let { route = it; here?.let(::follow) }
        }
    }

    private fun follow(l: Location) {
        if (demoing) return
        val s = spot(l)
        val r = route
        place = r?.locate(s)
        if (riding && dest?.spot != null || way != null) {
            offCount = if (r != null && place!!.off > 60 && l.speed > 2 && !joining(place!!)) offCount + 1 else 0
            if ((r == null || offCount >= 4) && SystemClock.elapsedRealtime() - routedAt > 15_000) findRoute()
        }
        val o = origin
        if (!packing && (o == null || metresBetween(o, s) > (if (bare) 1_000.0 else 450.0) || packRoute !== r)) pack(s, r)
        pose()
    }

    private fun pack(s: Spot, r: Route?) {
        packing = true
        Maps.streets(s, 1_200f, 1_500) { lines ->
            packing = false
            origin = s; packRoute = r; bare = lines.isEmpty()
            if (bare) { sentPack = null; tell(Msg("mapend")); return@streets }
            val plane = Plane(s)
            var line = FloatArray(0)
            if (r != null) {
                val done = r.locate(s).done
                val (spots, start) = r.slice(done - 700, done + 2_200)
                packStart = start
                line = simplify(FloatArray(spots.size * 2) { if (it % 2 == 0) plane.x(spots[it / 2]) else plane.y(spots[it / 2]) }, 3f)
            }
            val p = MapPack(++nextId, lines, line)
            sentPack = p; packAt = SystemClock.elapsedRealtime(); resent = 0
            dial.pack = p
            BridgeService.instance?.outMap(p.messages())
            pose()
        }
    }

    /** Where to draw us on the map the watch holds. */
    private fun pose() {
        if (demoing) return
        val l = here ?: return; val o = origin ?: return; val p = sentPack ?: return
        val moving = movedAt != 0L && SystemClock.elapsedRealtime() - movedAt < 120_000
        val r = route; val at = place
        // Being about as long proves nothing: Google's next turn must have matched ours at least once.
        if (r != null && at != null && at.off <= 40) when (r.turns(at.done, Nav.metres(MapsListener.current?.get("distance")), MapsListener.current?.get("arrow"))) {
            true -> proven = r; false -> proven = null; null -> {}
        }
        val fits = riding && r != null && at != null && at.off <= 40 && same(r, at.done) && proven === r
        // Google's numbers jump about; change our mind only after a few seconds of the same answer.
        if (fits == lineFits) lineCount++ else { lineFits = fits; lineCount = 1 }
        if (lineCount >= 3 && lineShown != fits) {
            lineShown = fits
            Events.add("red_line", "shown" to fits, "ours" to r?.let { Math.round(it.length - (at?.done ?: 0.0)) }, "google" to MapsListener.left, "off" to at?.let { Math.round(it.off) },
                "turn" to r?.turns(at?.done ?: 0.0, Nav.metres(MapsListener.current?.get("distance")), MapsListener.current?.get("arrow")))
        }
        if (lineCount >= 4 && riding && r != null && at != null && at.off <= 250 && !same(r, at.done) && SystemClock.elapsedRealtime() - triedAt > 60_000) tryOthers(r)
        val guiding = way != null && !riding
        if (!riding && !moving && !guiding || SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos > if (guiding) 20_000_000_000 else 6_000_000_000) return
        val plane = Plane(o); val s = spot(l)
        val heading = if (l.hasBearing() && (!l.hasSpeed() || l.speed > 1.5)) l.bearing else dial.heading
        tell(Msg.of("pos", "map" to p.id, "x" to Math.round(plane.x(s)), "y" to Math.round(plane.y(s)), "h" to Math.round(heading),
            "rd" to Math.round((place?.done ?: 0.0) - packStart).coerceAtLeast(0), "line" to ((lineShown || guiding && r != null) && packRoute === r)))
    }

    /** Once a second, from the service. */
    fun tick(linked: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (linked) dial.heardAt = now
        dial.speed(kmh()?.toFloat())
        dial.changed()
        locate()
        Roads.tick()
        if (now < peekUntil) cards()
        wayTick()
        Parked.linked(linked); Parked.tick(movedAt)
        if (rate == 2) pose()        // keeps the map alive between fixes, for example at a red light
        if (Rides.now != null && !riding && now - maxOf(movedAt, endedAt) > 5 * 60_000) { Rides.finish(); setDest(null) }
    }
}
