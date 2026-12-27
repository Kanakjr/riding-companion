package bike.phone

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import bike.dial.DialView
import bike.dial.Faces
import bike.dial.DialModel
import bike.shared.Road
import bike.shared.RoadPoint
import bike.shared.Spot
import bike.shared.metresBetween
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The phone app. Each screen is built from what is true now, and built again when that changes. */
class MainActivity : Activity() {
    private enum class At { RIDE, MAPS, RIDES, WATCH, WHERE, ROUTE, PICK, TRIP, FIX, ROADS, PARKED, FACES }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ui: Ui
    private lateinit var frame: FrameLayout
    private lateinit var tabs: LinearLayout
    private lateinit var tabRule: View
    private var at = At.RIDE
    private var built = ""
    private val live = ArrayList<() -> Unit>()       // small updates that do not need a rebuild
    private var plan: Place? = null
    private var planRoute: bike.shared.Route? = null
    private var planNote = ""
    private var saving: String? = null               // "home" or "work" while choosing one
    private var trip: Trip? = null
    private var pick: Spot? = null
    private var testing = false
    private var linkedAt = SystemClock.elapsedRealtime()

    private val bridge get() = BridgeService.instance
    private val linked get() = bridge?.linked == true
    private val prefs by lazy { getSharedPreferences("bridge", MODE_PRIVATE) }
    private val bluetooth = arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ride.init(this)
        ui = Ui(this)
        window.statusBarColor = BACK; window.navigationBarColor = BACK
        frame = FrameLayout(this); tabs = ui.row()
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BACK); fitsSystemWindows = true
            addView(frame, LinearLayout.LayoutParams(-1, 0, 1f)); tabRule = ui.rule(); addView(tabRule); addView(tabs, LinearLayout.LayoutParams(-1, ui.dp(72)))
        })
        if (has(bluetooth[0])) BridgeService.start(this)
        else requestPermissions(bluetooth + if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray(), 1)
        took(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); took(intent) }

    /** A place shared from Google Maps. */
    private fun took(i: Intent) {
        i.getStringExtra("replay")?.let(::replay)
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) i.getStringExtra("face")?.let { Ride.face = it }   // for trying screens from the Mac
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("demo")) { Demo.remove(); Demo.add { if (at == At.RIDES) go(At.RIDES) } }
        if (i.action != Intent.ACTION_SEND) return
        val text = listOfNotNull(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT)).lastOrNull() ?: return
        i.action = null
        go(At.WHERE)
        Places.read(text) { p -> if (p == null) say("Could not read that place. Try sharing it again.") else if (saving != null) choose(p) else show() }
    }

    /** "FROM-TO" rides those seconds of files/replay.csv as if they came from the GPS; debug builds only, for emulators. */
    private fun replay(range: String) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val r = java.io.File(filesDir, "replay.csv").takeIf { it.exists() }?.readLines()?.mapNotNull(RoadPoint::of) ?: return
        val (from, to) = range.split('-').map { it.toInt() }
        val way = if (from <= to) (from..to).toList() else (from downTo to).toList()
        Ride.replaying = true
        for (n in 0 until way.size - 1) handler.postDelayed({
            val p = r[way[n]]; val l = android.location.Location("replay")
            l.latitude = p.spot.lat; l.longitude = p.spot.lon; l.accuracy = 5f; l.speed = p.kmh / 3.6f; l.time = System.currentTimeMillis()
            l.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            l.bearing = l.bearingTo(android.location.Location("next").apply { latitude = r[way[n + 1]].spot.lat; longitude = r[way[n + 1]].spot.lon })
            android.util.Log.i("bike", "replay ${way[n]}"); Ride.fix(l)
        }, n * 1_000L)
    }

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (has(bluetooth[0])) BridgeService.start(this)
        Ride.locate(); built = ""; show()
    }

    override fun onResume() {
        super.onResume(); Ride.visible = true; linkedAt = SystemClock.elapsedRealtime()
        if (has(bluetooth[0])) BridgeService.start(this)      // also gives the running service its location again
        handler.post(refresh)
    }
    override fun onPause() { handler.removeCallbacks(refresh); Ride.visible = false; Ride.dial.onChange = {}; super.onPause() }
    private val refresh = object : Runnable { override fun run() { Maps.poll(); show(); handler.postDelayed(this, 1_000) } }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (at == At.RIDE) super.onBackPressed() else up() }
    private fun up() = go(when (at) { At.ROUTE, At.PICK -> At.WHERE; At.TRIP, At.ROADS -> At.RIDES; At.FACES -> At.WATCH; else -> { saving = null; At.RIDE } })
    private fun go(to: At) { at = to; built = ""; show() }
    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---- what decides the screen

    private fun reads() = getSystemService(android.app.NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(this, MapsListener::class.java))
    private fun todo() = listOf(bridge?.watchInfo?.contains("not seen") != false && !prefs.getBoolean("met", false), !reads(), !Ride.allowed(), bridge?.overlay == false, !Maps.any()).count { it }

    private fun show() {
        if (linked) { linkedAt = SystemClock.elapsedRealtime(); prefs.edit().putBoolean("met", true).apply() }
        val missing = !linked && SystemClock.elapsedRealtime() - linkedAt > 10_000   // a few seconds to link is normal
        val setup = at == At.RIDE && !Ride.riding && !prefs.getBoolean("later", false) && todo() > 0
        val key = when (at) {
            At.RIDE -> if (setup) "setup${todo()}$linked${bridge?.overlay}${Maps.progress.isEmpty()}${reads()}${Ride.allowed()}" else if (Ride.riding) (if (missing) "missing" else "riding") + Ride.dest?.name else "home${Parked.spot}"
            At.MAPS -> "maps" + Maps.regions.map { "${Maps.have(it.file)}${Maps.progress[it.file]?.failed}" }
            At.RIDES -> "rides${Rides.all().size}${Roads.map.hashCode()}"
            At.ROADS -> "roads${Roads.map.hashCode()}"
            At.WHERE -> "where${Places.reading}${Places.shared}${Places.spots().hashCode()}"
            At.ROUTE -> "route${planRoute.hashCode()}$planNote"
            At.FACES -> "faces${Ride.face}"
            At.WATCH -> "display${Ride.face}"
            else -> at.name
        }
        if (key != built) {
            built = key; live.clear(); frame.clear()
            frame.addView(when (at) {
                At.RIDE -> if (setup) setup() else if (!Ride.riding) home() else if (missing) fix() else riding()
                At.MAPS -> maps(); At.RIDES -> rides(); At.WATCH -> watch(); At.WHERE -> where(); At.ROUTE -> route(); At.PICK -> pick(); At.TRIP -> tripPage(trip!!); At.FIX -> fix(); At.ROADS -> roads(); At.PARKED -> parked(); At.FACES -> faces()
            })
            tabBar(setup)
        }
        live.forEach { it() }
    }

    private fun tabBar(hidden: Boolean) {
        tabs.visibility = if (hidden || at in listOf(At.WHERE, At.ROUTE, At.PICK)) View.GONE else View.VISIBLE
        tabRule.visibility = tabs.visibility
        tabs.clear()
        for ((t, icon, name) in listOf(Triple(At.RIDE, Icons.RIDE, "Ride"), Triple(At.MAPS, Icons.MAP, "Maps"), Triple(At.RIDES, Icons.BARS, "Rides"), Triple(At.WATCH, Icons.WATCH, "Display"))) {
            val on = t == at || t == At.RIDES && (at == At.TRIP || at == At.ROADS) || t == At.WATCH && at == At.FACES || t == At.RIDE && (at == At.FIX || at == At.PARKED)
            tabs.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isSelected = on; contentDescription = name
                addView(IconView(this@MainActivity, icon, if (on) RED else DIM), ui.dp(26), ui.dp(26))
                addView(ui.text(name, 16, if (on) IVORY else DIM).apply { setPadding(0, ui.dp(4), 0, 0) }, -2, -2)
                setOnClickListener { go(t) }
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    /** A page that scrolls if the phone is short; [foot] stays at the bottom. */
    private fun page(foot: View?, vararg v: View) = FrameLayout(this).apply {
        val inner = ui.col(20, *v).apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(16)) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(ScrollView(context).apply { tag = "page"; isVerticalScrollBarEnabled = false; addView(inner) }, LinearLayout.LayoutParams(-1, 0, 1f))
            foot?.let { addView(it, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(16)) }) }
        })
    }

    private fun dial(size: Number): View {
        val d = DialView(this, Ride.dial, copy = true)
        Ride.dial.onChange = { d.update() }; d.update()
        d.contentDescription = "What the display shows"
        return ui.centred(d, size)
    }

    /** The same, but a swipe or a tap puts the next main screen on the display. */
    private fun swipeDial(size: Int): View {
        val d = DialView(this, Ride.dial, copy = true).apply { isClickable = false }
        Ride.dial.onChange = { d.update() }; d.update()
        val name = ui.text("", 17, DIM).apply { gravity = Gravity.CENTER }
        val s = FaceSwiper(this, d, ui.dp(size)) { name.text = Faces.name(Ride.face); if (!linked) say("The display gets it when it links.") }
        live.add { name.text = Faces.name(Ride.face) }
        s.contentDescription = "Main screen. Swipe or tap to change it."
        return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(s, LinearLayout.LayoutParams(-1, ui.dp(size))); addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) }) }
    }

    private fun link(): View {
        val (v, set) = ui.status()
        live.add { if (linked) set("Linked", GREEN) else set("No link", AMBER) }
        v.setOnClickListener { if (!linked) go(At.FIX) }
        return v
    }

    private fun figures(vararg f: Pair<String, () -> String>) = ui.row().apply {
        for ((name, value) in f) {
            val (v, n) = ui.figure(value(), name)
            live.add { value().let { if (n.text != it) n.text = it } }
            addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun heat() = bridge?.temp?.takeIf { linked }?.let { "${Math.round(it)}°" } ?: "-"
    private fun charge() = bridge?.level?.takeIf { linked }?.let { "$it%" } ?: "-"
    private fun km(m: Double) = if (m < 9_950) "%.1f km".format(m / 1000) else "${Math.round(m / 1000)} km"
    private fun far(p: Place) = Ride.at?.let { h -> p.spot?.let { km(metresBetween(h, it)) } }

    // ---- Ride

    private fun setup(): View {
        val n = todo()
        val small = { s: String, tap: () -> Unit -> ui.button(s, height = 44, size = 17, tap = tap) }
        fun step(done: Boolean, icon: String, title: String, note: String, button: String, tap: () -> Unit) =
            ui.item(if (done) Icons.CHECK else icon, title, note, if (done) null else small(button, tap), if (done) GREEN else DIM)
        val met = prefs.getBoolean("met", false)
        val getting = Maps.regions.firstOrNull { Maps.progress[it.file] != null }
        return page(ui.col(10, ui.button("Show a demo turn", back = PANEL2) { testTurn() }, ui.button("Later", back = BACK, height = 44, size = 17) { prefs.edit().putBoolean("later", true).apply(); show() }),
            dial(170), ui.text(if (n == 1) "One thing left" else "$n things left", 32).apply { gravity = Gravity.CENTER },
            ui.list(
                step(met, Icons.WATCH, "Find the display", if (met) "Bluetooth" else "Open Bike companion on the display", "Allow") { requestPermissions(bluetooth, 1) },
                step(reads(), Icons.CROSS, "Read turns from Google Maps", "Only its navigation notice", "Allow") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                step(Ride.allowed(), Icons.CROSS, "Your location", "To move the map, stays on the phone", "Allow") { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2) },
                step(bridge?.overlay == true, Icons.CROSS, "Display opens by itself", if (bridge?.overlay == null) "Checked when the display links" else "One switch on the display", "How") {
                    tell("On the display, hold a finger on the dial, tap \"Display over apps\", then turn on Bike companion.") },
                step(Maps.any(), Icons.GET, "Map of your area", getting?.let { progress(it) } ?: "About 200 MB, once, on Wi-Fi", if (getting == null) "Get" else "See") { if (getting == null) getHere() else go(At.MAPS) }))
    }

    private fun home() = page(ui.button("Where to?", Icons.SEARCH) { go(At.WHERE) },
        ui.header("Ready to ride", end = link()), swipeDial(if (Parked.spot == null) 280 else 228),
        *listOfNotNull(parkedItem()).map { ui.list(it) }.toTypedArray(),
        figures("Display heat" to ::heat, "Charge" to ::charge, "km since fuel" to { "${Math.round(Rides.sinceFuel())}" }),
        ui.row().apply {
            fun quick(icon: String, name: String, tap: () -> Unit) = addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = ui.box(PANEL); isClickable = true; contentDescription = name
                addView(IconView(context, icon, RED), ui.dp(26), ui.dp(26)); addView(ui.text(name, 17).apply { setPadding(0, ui.dp(8), 0, 0) }, -2, -2)
                setOnClickListener { tap() }
            }, LinearLayout.LayoutParams(0, ui.dp(84), 1f).apply { if (childCount > 0) marginStart = ui.dp(10) })
            quick(Icons.HOME, "Home") { saved("home") }; quick(Icons.WORK, "Work") { saved("work") }
            quick(Icons.FUEL, "Fuel") { search("petrol pump") }; quick(Icons.FOOD, "Food") { search("restaurants") }
        })

    private fun ago(t: Long): String { val m = (System.currentTimeMillis() - t) / 60_000
        return if (m < 1) "just now" else if (m < 60) "$m min ago" else if (m < 24 * 60) "${m / 60} h ago" else "${m / 1_440} ${if (m < 2_880) "day" else "days"} ago" }

    private fun parkedItem(): View? {
        val s = Parked.spot ?: return null
        val end = ui.text("", 18); live.add { end.text = Ride.at?.let { val d = metresBetween(it, s); if (d < 1_000) "${Math.round(d / 10) * 10} m" else km(d) }.orEmpty() }
        val note = "Switched off " + ago(Parked.at)
        return ui.item(Icons.PIN, "Your bike", note, end) { go(At.PARKED) }
    }

    /** Where the bike was switched off. */
    private fun parked(): View {
        val s = Parked.spot ?: return page(null, ui.header("Your bike", { up() }), ui.text("The bike is on.", 18))
        val map = StreetView(this, free = true, pin = false).apply { target = s; me = Ride.at; Ride.at?.takeIf { metresBetween(it, s) in 60.0..5_000.0 }?.let { area = listOf(it, s) } ?: run { centre = s; across = 500f }
            contentDescription = "Map showing where the bike is" }
        live.add { Ride.at?.let { if (it != map.me) { map.me = it; map.invalidate() } } }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.header("Your bike", { up() }).apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12)) })
            addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(ui.col(14, ui.text("Switched off here " + SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(Parked.at)), 17, DIM), ui.button("Show in Google Maps", Icons.PIN) {
                val at = "%.6f,%.6f".format(Locale.US, s.lat, s.lon)
                try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:$at?q=$at(My+bike)"))) } catch (e: Exception) { say("No maps app on this phone.") }
            }).apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(16)) })
        }
    }

    private fun saved(key: String) { val p = Places.saved(key); if (p != null) open(p) else { saving = key; go(At.WHERE) } }
    private fun search(s: String?) { if (!Places.search(this, s)) say("Google Maps is not on this phone.") }

    private fun riding(): View {
        val bar = ui.row().apply { background = ui.box(PANEL, 16, false); setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4)) }
        val marks = listOf("auto" to "Auto", "map" to "Map", "arrow" to "Arrow").map { (k, name) ->
            val t = ui.text(name, 18).apply { gravity = Gravity.CENTER; isClickable = true; setOnClickListener { Ride.view = k; show() } }
            bar.addView(t, LinearLayout.LayoutParams(0, ui.dp(46), 1f)); k to t
        }
        live.add { for ((k, t) in marks) { val on = Ride.view == k; t.isSelected = on; t.setTextColor(if (on) BACK else IVORY); t.background = if (on) ui.box(IVORY, 12) else null } }
        val note = ui.text("", 16, DIM).apply { gravity = Gravity.CENTER }
        live.add { note.text = when { Ride.dial.pack == null -> "No map saved here, so the display shows the arrow."; Ride.dest?.spot == null -> "Started in Google Maps, so the map has no red line."; !Ride.lineShown -> "The red line shows once Google's next turn matches it."; else -> "" } }
        val foot = ui.row().apply {
            // End is on the left because Google Maps' small floating window sits on the right.
            addView(ui.button("End", back = PANEL2) { Ride.end(); go(At.RIDE) }, LinearLayout.LayoutParams(ui.dp(100), -2))
            addView(ui.button("Open Google Maps") { if (!Places.openMaps(this@MainActivity)) say("Google Maps is not on this phone.") }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10) })
        }
        return page(foot, ui.header(Ride.dest?.let { "Riding to ${it.name}" } ?: "Riding", end = link()), dial(300), bar,
            figures("Arrive" to { MapsListener.arrive ?: "-" }, "Left" to { MapsListener.left?.let { km(it.toDouble()) } ?: "-" }, "Display heat" to ::heat), note)
    }

    private fun fix(): View {
        val said = ui.text("", 18).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.12f) }
        live.add {
            val b = bridge; val ago = b?.replyAt?.takeIf { it > 0 }?.let { (System.currentTimeMillis() - it) / 60_000 }
            said.text = (if (Ride.riding) "Google Maps keeps talking on the phone. " else "") + when {
                b?.problem?.isNotEmpty() == true -> b.problem + "."
                ago == null -> "The display has not answered yet."
                ago < 1 -> "Last heard from the display just now."
                else -> "Last heard from the display $ago ${if (ago == 1L) "minute" else "minutes"} ago."
            }
            if (linked && at == At.FIX) handler.post { go(At.RIDE) }
        }
        val again = ui.button("Try again") { if (has(bluetooth[0])) { BridgeService.start(this); bridge?.retry() } else requestPermissions(bluetooth, 1) }
        val foot = if (!Ride.riding) again else ui.row().apply {
            addView(ui.button("End", back = PANEL2) { Ride.end(); go(At.RIDE) }, LinearLayout.LayoutParams(ui.dp(100), -2))
            addView(again, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10) })
        }
        return page(foot,
            ui.header("Display is missing", if (at == At.FIX) ({ up() }) else null, link()), dial(270), said,
            ui.list(ui.item(Icons.RIDE, "Is the bike on?", "The display may have no power", tint = AMBER),
                ui.item(Icons.WATCH, "Is its Bluetooth on?", "Swipe down on the display to check", tint = AMBER)))
    }

    // ---- Where to

    private fun where(): View {
        val key = saving
        val parts = ArrayList<View>()
        parts.add(ui.header(if (key == null) "Where to?" else "Where is ${key}?", { up() }))
        parts.add(ui.row().apply {
            background = ui.box(PANEL); minimumHeight = ui.dp(60); setPadding(ui.dp(18), 0, ui.dp(18), 0); isClickable = true
            addView(IconView(context, Icons.SEARCH, RED), ui.dp(24), ui.dp(24)); addView(ui.text("Search in Google Maps", 19).apply { setPadding(ui.dp(12), 0, 0, 0) })
            setOnClickListener { search(null) }
        })
        parts.add(ui.text("Found it there? Tap Share, then Bike companion.", 16, DIM))
        val p = Places.shared
        if (Places.reading) parts.add(ui.text("Reading the place…", 18))
        else if (p != null) parts.add(ui.row().apply {
            background = ui.box(IVORY, 16, false); setPadding(ui.dp(18), ui.dp(16), ui.dp(16), ui.dp(16))
            addView(IconView(context, Icons.SHARE, 0xFFB5341B.toInt()), ui.dp(24), ui.dp(24))
            addView(ui.col(4, ui.text(p.name, 19, BACK).apply { maxLines = 2 }, ui.text(if (p.spot == null) "No exact spot, so no red line" else p.note, 16, 0xFF4F4A41.toInt())), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(14); marginEnd = ui.dp(10) })
            addView(ui.button(if (key == null) "Ride" else "Save", back = BACK, height = 46, size = 18) { choose(p) })
        })
        fun line(icon: String, q: Place) = ui.item(icon, q.name, q.note.ifEmpty { null }, far(q)?.let { ui.text(it, 18) }) { choose(q) }
        val saved = ArrayList<View>()
        if (key == null) for ((k, icon, name) in listOf(Triple("home", Icons.HOME, "Home"), Triple("work", Icons.WORK, "Work"))) {
            val s = Places.saved(k)
            saved.add(if (s != null) line(icon, s).also { v -> hold(v) { forget(k, name) } } else ui.item(icon, name, "Tap to set it") { saving = k; go(At.WHERE) })
        } else saved.add(ui.item(Icons.RIDE, "Where I am now", null) { Ride.at?.let { choose(Place("", "", it)) } ?: say("Still looking for your location.") })
        saved.add(ui.item(Icons.PIN, "Pick a spot on the map", "Works without internet") { pick = null; go(At.PICK) })
        parts.add(ui.col(10, ui.text(if (key == null) "Saved" else "Or", 18, DIM), ui.list(*saved.toTypedArray())))
        val recent = Places.recent().filter { r -> r.name != "Home" && r.name != "Work" }.take(5)
        if (recent.isNotEmpty()) parts.add(ui.col(10, ui.text("Recent", 18, DIM), ui.list(*recent.map { line(Icons.CLOCK, it.copy(note = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(it.at)))) }.toTypedArray())))
        val spots = Places.spots()
        if (spots.isNotEmpty()) parts.add(ui.col(10, ui.text("Saved on the bike", 18, DIM), ui.list(*spots.map { q -> line(Icons.PIN, q).also { v -> hold(v) { spot(q) } } }.toTypedArray()), ui.text("Hold one to rename or delete it.", 16, DIM)))
        return page(null, *parts.toTypedArray())
    }

    /** Rows are wrapped with a rule on top, so reach the part that takes touches. */
    private fun hold(v: View, act: () -> Unit) = ((v as LinearLayout).getChildAt(1)).setOnLongClickListener { act(); true }
    private fun forget(k: String, name: String) = AlertDialog.Builder(this).setMessage("Set a different $name?")
        .setPositiveButton("Change") { _, _ -> Places.save(k, null); saving = k; go(At.WHERE) }.setNegativeButton("Keep", null).show()

    /** A spot saved with the button: give it a real name, or drop it. */
    private fun spot(p: Place) {
        val box = android.widget.EditText(this).apply { setText(p.name); selectAll() }
        AlertDialog.Builder(this).setTitle("Saved spot").setView(box)
            .setPositiveButton("Save name") { _, _ -> box.text.toString().trim().take(40).takeIf { it.isNotEmpty() }?.let { Places.renameSpot(p.at, it) }; go(At.WHERE) }
            .setNegativeButton("Delete") { _, _ -> Places.dropSpot(p.at); go(At.WHERE) }.setNeutralButton("Cancel", null).show()
    }

    private fun choose(p: Place) {
        val key = saving ?: return open(p)
        val name = if (key == "home") "Home" else "Work"
        Places.save(key, p.copy(name = name, note = p.name.takeIf { it != "Dropped spot" }.orEmpty()))
        saving = null; Places.shared = null
        say("$name saved"); go(At.RIDE)
    }

    private fun open(p: Place) { plan = p; planRoute = null; planNote = ""; go(At.ROUTE); work(p) }

    private fun work(p: Place) {
        val from = Ride.at; val to = p.spot
        planNote = when {
            to == null -> "spot"
            from == null -> "here"
            else -> { val need = Maps.roadFiles(from, to).filter { !Maps.have(it) }
                if (need.isNotEmpty()) "roads" else { Maps.route(from, to) { r, _ -> if (plan == p) { planRoute = r; planNote = if (r == null) "none" else "ok"; show() } }; "working" } }
        }
        show()
    }

    private fun route(): View {
        val p = plan!!
        val map = StreetView(this).apply { me = Ride.at; target = p.spot; planRoute?.let { line = it.spots } ?: run { centre = p.spot ?: Ride.at } }
        val said = "Google Maps gives the turns. The red line is our own route. It shows only while it matches Google's turns. Google always wins."
        val (ok, note) = when (planNote) {
            "ok" -> true to "Red line ready"
            "working" -> null to "Working out the red line…"
            "roads" -> false to "Roads for the red line are not saved here"
            "spot" -> false to "No exact spot, so the display shows no red line"
            "here" -> false to "Still looking for your location"
            else -> false to "No red line for this ride"
        }
        if (planNote == "here") live.add { if (Ride.at != null) handler.post { work(p) } }
        if (planNote == "roads") live.add { val a = Ride.at; if (a != null && p.spot != null && Maps.roadFiles(a, p.spot).all(Maps::have)) handler.post { work(p) } }
        val lines = ui.col(8, tick(note, ok))
        val streets = ui.col(0); lines.addView(streets)
        live.add { if (map.fresh > 0 && streets.childCount == 0) streets.addView(tick("Streets saved", true).apply { setPadding(0, ui.dp(8), 0, 0) }) }
        if (planNote == "roads") lines.addView(ui.button("Get the roads, about 25 MB", Icons.GET, PANEL2, height = 48, size = 18) {
            Maps.roads(Maps.roadFiles(Ride.at!!, p.spot!!)); say("Downloading on Wi-Fi") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(10) })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(FrameLayout(context).apply {
                addView(map, -1, -1)
                addView(IconView(context, Icons.BACK, IVORY).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES; contentDescription = "Back"; isClickable = true; background = ui.box(BACK, 24); setOnClickListener { up() } },
                    FrameLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply { setMargins(ui.dp(14), ui.dp(14), 0, 0) })
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(ui.col(16, ui.row().apply {
                addView(ui.text(p.name.ifEmpty { "Dropped spot" }, 30).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.text(planRoute?.let { km(it.length) } ?: far(p).orEmpty(), 24))
            }, ui.text(said, 17).apply { setLineSpacing(0f, 1.12f) }, lines, ui.button("Start in Google Maps") { begin(p) }).apply { setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(16)) })
        }
    }

    private fun tick(s: String, ok: Boolean?) = ui.row().apply {
        addView(IconView(context, if (ok == true) Icons.CHECK else if (ok == null) Icons.CLOCK else Icons.WARN, if (ok == true) GREEN else if (ok == null) DIM else AMBER), ui.dp(24), ui.dp(24))
        addView(ui.text(s, 17).apply { setPadding(ui.dp(10), 0, 0, 0) })
    }

    private fun begin(p: Place) {
        val r = planRoute
        if (!Places.start(this, p)) return say("Google Maps is not on this phone.")
        Ride.plan(p, r); Places.shared = null; at = At.RIDE; built = ""
    }

    private fun pick(): View {
        val map = StreetView(this, free = true).apply { centre = pick ?: Ride.at ?: Spot(18.9225, 72.8332); me = Ride.at; across = 2_500f; contentDescription = "Map. Drag to move the pin." }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.header("Pick a spot", { up() }).apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12)) })
            addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
            val none = ui.text("", 17, DIM); live.add { none.text = if (map.fresh == 0) "No streets saved here yet. Get the map first." else "Drag the map until the dot is on the place." }
            addView(ui.col(14, none, ui.button(if (saving == null) "Ride here" else "Save this spot") { pick = map.centre; choose(Place("Dropped spot", "", map.centre)) }).apply { setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(16)) })
        }
    }

    // ---- Maps

    private fun progress(r: Maps.Region) = Maps.progress[r.file]?.let {
        when { it.failed -> "Stopped before the end"; it.waiting -> "Waiting for Wi-Fi"; it.total > 0 -> "${it.done * 100 / it.total}% of ${r.mb} MB, on Wi-Fi"; else -> "Starting" }
    }

    private fun getHere() {
        val s = Ride.at ?: return say("Allow location first, then try again.")
        val fits = Maps.regions.filter { it.holds(s) }
        when (fits.size) {
            0 -> { say("Pick your region from the list."); go(At.MAPS) }
            1 -> get(fits[0])
            else -> AlertDialog.Builder(this).setTitle("Which one are you in?").setItems(fits.map { "${it.name}: ${it.states}" }.toTypedArray()) { _, i -> get(fits[i]) }.show()
        }
    }

    private fun get(r: Maps.Region) { Maps.get(r, Ride.at)?.let(::tell) ?: say("Downloading on Wi-Fi"); show() }
    private fun tell(s: String) { AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show() }

    private fun maps(): View {
        val map = StreetView(this).apply { centre = Ride.at; me = Ride.at; across = 2_000f }
        val rows = Maps.regions.map { r ->
            val p = Maps.progress[r.file]
            when {
                p?.failed == true -> ui.item(Icons.WARN, r.name, "Stopped before the end", ui.button("Retry", height = 44, size = 17) { get(r) }, AMBER)
                p != null -> {
                    val note = ui.text("", 16, DIM); val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(RED) }
                    live.add { note.text = progress(r) ?: "Finishing"; Maps.progress[r.file]?.let { if (it.total > 0) bar.progress = (it.done * 1000 / it.total).toInt() } }
                    val v = ui.item(Icons.GET, r.name, null, ui.button("Stop", back = PANEL2, height = 44, size = 17) { Maps.stop(r.file); show() })
                    ((v as LinearLayout).getChildAt(1) as LinearLayout).getChildAt(1).let { (it as LinearLayout).addView(bar, -1, ui.dp(14)); it.addView(note) }
                    v
                }
                Maps.have(r.file) -> ui.item(Icons.CHECK, r.name, r.states, ui.text("${r.mb} MB", 18), GREEN) {
                    AlertDialog.Builder(this).setTitle(r.name).setItems(arrayOf("Get the newest map", "Delete it")) { _, i -> if (i == 0) get(r) else { Maps.delete(r.file); handler.postDelayed({ built = ""; show() }, 500) } }.show()
                }
                else -> ui.item(Icons.GET, r.name, r.states, ui.text("${r.mb} MB", 18, DIM), DIM) {
                    AlertDialog.Builder(this).setMessage("Get ${r.name}? ${r.mb} MB, only on Wi-Fi.").setPositiveButton("Get") { _, _ -> get(r) }.setNegativeButton("Cancel", null).show()
                }
            }
        }
        val used = ui.text("", 17, DIM); live.add { used.text = "${Maps.usedMb()} MB used" }
        live.add { if (map.centre == null) Ride.at?.let { map.centre = it; map.me = it; map.invalidate() } }
        val list = page(null, ui.header("Offline maps", end = used), ui.button("Get the map for where I am", Icons.GET) { getHere() }, ui.list(*rows.toTypedArray()),
            ui.text("Maps come from OpenStreetMap. Your rides and location never leave this phone.", 16, DIM).apply { setLineSpacing(0f, 1.12f) })
        return if (!Maps.any()) list else LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(map, -1, ui.dp(200)); addView(list, LinearLayout.LayoutParams(-1, 0, 1f)) }
    }

    // ---- Rides

    private fun day(t: Trip) = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault()).format(Date(t.start))
    private fun fuel() = ui.item(Icons.FUEL, "Since last fuel", "${Math.round(Rides.sinceFuel())} km", ui.button("Filled up", back = PANEL2, height = 44, size = 17) { Rides.filledUp(); go(at) })

    private fun rides(): View {
        val all = Rides.all()
        if (all.isEmpty()) return page(null, ui.header("Rides"), ui.text("Your rides show up here after the first one. They are kept on this phone only.", 18).apply { setLineSpacing(0f, 1.12f) }, ui.list(fuel()), demoButton())
        return page(null, ui.header("Rides"), ui.list(fuel(), *roadItem(), *all.map { t -> ui.item(Icons.BARS, t.name, day(t), ui.text(km(t.metres), 18)) { trip = t; go(At.TRIP) } }.toTypedArray()),
            ui.text(if (Demo.on) "Demo rides are on. They are made up, and never cause a warning on a real ride." else "Kept on this phone only.", 16, DIM).apply { setLineSpacing(0f, 1.12f) }, demoButton())
    }
    private fun demoButton() = ui.button(if (Demo.busy) "Making demo rides\u2026" else if (Demo.on) "Remove demo rides" else "Add demo rides", back = PANEL2, height = 48, size = 17) {
        if (Demo.on) { Demo.remove(); go(At.RIDES) }
        else if (!Demo.busy) { Demo.add { n -> if (n == 0) say("Get the Western India map first, in the Maps tab."); if (at == At.RIDES) go(At.RIDES) }; go(At.RIDES) }
    }

    private fun roadItem(): Array<View> {
        val m = Roads.map?.takeIf { it.pieces.isNotEmpty() || it.bumps.isNotEmpty() } ?: return emptyArray()
        return arrayOf(ui.item(Icons.MAP, "Road map", "${m.bumps.size} known ${if (m.bumps.size == 1) "bump" else "bumps"}", ui.text(km(m.metres), 18)) { go(At.ROADS) })
    }

    /** All rides on one map. */
    private fun roads(): View {
        val m = Roads.map ?: return page(null, ui.header("Road map", { up() }))
        val map = StreetView(this, free = true, pin = false).apply {
            pieces = m.pieces.sortedBy { it.first }.map { (g, s) -> shades[g] to s }; dots = m.bumps.map { it.spot }; me = Ride.at
            area = m.pieces.flatMap { listOf(it.second.first(), it.second.last()) } + m.bumps.map { it.spot }
            contentDescription = "Map of all roads ridden. Drag to move, pinch to zoom."
        }
        fun mark(colour: Int, name: String) = ui.row().apply { gravity = Gravity.CENTER
            addView(View(context).apply { background = ui.box(colour, 6, false) }, ui.dp(12), ui.dp(12)); addView(ui.text(name, 17).apply { setPadding(ui.dp(7), 0, 0, 0) }) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ui.header("Road map", { up() }, ui.text(km(m.metres), 18, DIM)).apply { setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12)) })
            addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(ui.col(12, ui.row().apply { for ((i, n) in listOf("Smooth", "Fair", "Rough", "Bump").withIndex()) addView(mark((shades + RED)[i], n), LinearLayout.LayoutParams(0, -2, 1f)) },
                ui.text(if (Ride.warns) "The display warns you a few seconds before a red dot, when you come the same way again." else "Bump warnings are off. Turn them on in the Display tab.", 16, DIM).apply { setLineSpacing(0f, 1.12f) }).apply {
                if (Roads.marked > 0) addView(ui.button("Remove the last spot you marked", back = PANEL2, height = 48, size = 17) { Roads.unmark(); say("Removed.") }, LinearLayout.LayoutParams(-1, ui.dp(48)).apply { topMargin = ui.dp(12) })
                setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(16)) })
        }
    }

    private fun tripPage(t: Trip): View {
        val road = Roads.of(t); val bumps = Road.bumps(road); val grades = Road.grades(road)
        val map = StreetView(this).apply {
            line = t.track; if (road.size >= 20) { pieces = stretches(road, grades); dots = bumps.map { it.spot }; plain = true }; me = t.track.firstOrNull(); target = t.track.lastOrNull()
        }
        val body = page(null, ui.header(t.name, { up() }), ui.text(day(t), 17, DIM),
            figures("km" to { "%.1f".format(t.metres / 1000) }, "riding" to { "%d:%02d".format(t.minutes / 60, t.minutes % 60) }, "turns" to { "${t.turns}" }),
            roadCard(road, bumps, grades),
            ui.col(10, ui.text(if (t.heat.isEmpty()) "No display heat for this ride" else "Display heat, highest ${Math.round(t.heat.max())}°", 17, DIM), Bars(t.heat).apply { minimumHeight = ui.dp(if (t.heat.isEmpty()) 1 else 80) }),
            ui.list(ui.item(Icons.CROSS, "Delete this ride", null, tint = DIM) {
                AlertDialog.Builder(this).setMessage("Delete this ride? It cannot be brought back.").setPositiveButton("Delete") { _, _ -> Rides.delete(t); go(At.RIDES) }.setNegativeButton("Keep", null).show() }))
        return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(map, -1, ui.dp(260)); addView(body, LinearLayout.LayoutParams(-1, 0, 1f)) }
    }

    private val shades = listOf(GREEN, IVORY, AMBER)

    /** Seconds next to each other with the same grade become one line; a gap in time breaks it. */
    private fun stretches(road: List<RoadPoint>, grades: List<Int>): List<Pair<Int, List<Spot>>> {
        val out = ArrayList<Pair<Int, List<Spot>>>()
        var i = 0
        while (i < road.size - 1) {
            var j = i + 1
            while (j < road.size && grades[j] == grades[i] && road[j].t - road[j - 1].t < 4_000) j++
            val end = if (j < road.size && road[j].t - road[j - 1].t < 4_000) j else j - 1
            if (end > i) out.add(shades[grades[i]] to road.subList(i, end + 1).map { it.spot })
            i = maxOf(j, i + 1)
        }
        return out
    }

    private fun roadCard(road: List<RoadPoint>, bumps: List<RoadPoint>, grades: List<Int>): View {
        if (road.size < 20) return ui.text("No road feel for this ride", 17, DIM)
        fun share(g: Int) = "${Math.round(grades.count { it == g } * 100f / grades.size)}%"
        return ui.col(12, ui.text("The road, as the handlebar felt it", 19),
            ui.row().apply {
                for ((g, name) in listOf("Smooth", "Fair", "Rough").withIndex()) addView(ui.col(4, ui.text(share(g), 26, shades[g]).apply { gravity = Gravity.CENTER }, ui.text(name, 16, DIM).apply { gravity = Gravity.CENTER }), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.col(4, ui.text("${bumps.size}", 26, RED).apply { gravity = Gravity.CENTER }, ui.text("Bumps", 16, DIM).apply { gravity = Gravity.CENTER }), LinearLayout.LayoutParams(0, -2, 1f))
            },
            ui.text("Compared within this ride. Still learning what a pothole feels like.", 16, DIM).apply { setLineSpacing(0f, 1.12f) })
    }

    /** Watch heat over the ride; yellow from 42°. */
    private inner class Bars(val h: List<Double>) : View(this) {
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: android.graphics.Canvas) {
            if (h.isEmpty()) return
            val n = minOf(18, h.size); val w = width / n.toFloat()
            for (i in 0 until n) {
                val part = h.subList(i * h.size / n, maxOf(i * h.size / n + 1, (i + 1) * h.size / n)); val v = part.max()
                val top = height * (1 - ((v - 20) / 28).coerceIn(0.08, 1.0)).toFloat()
                p.color = if (v >= 42) AMBER else IVORY
                c.drawRoundRect(i * w + w * .1f, top, (i + 1) * w - w * .1f, height.toFloat(), 6f, 6f, p)
            }
        }
    }

    // ---- Watch

    /** Every main screen as a small picture; a tap puts it on the watch. */
    private fun faces(): View {
        val rows = Faces.ALL.chunked(2).map { two ->
            ui.row().apply {
                gravity = Gravity.TOP
                for ((i, f) in two.withIndex()) addView(LinearLayout(context).apply {
                    val on = f.first == Ride.face
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isSelected = on
                    background = ui.box(if (on) PANEL2 else PANEL); contentDescription = f.second; setPadding(0, ui.dp(14), 0, ui.dp(12))
                    val look = DialModel().apply { face = f.first; heardAt = Long.MAX_VALUE / 2 }
                    addView(DialView(context, look, copy = true).apply { isClickable = false }, ui.dp(128), ui.dp(128))
                    addView(ui.text(if (on) "${f.second} \u2713" else f.second, 17, if (on) IVORY else DIM).apply { setPadding(0, ui.dp(10), 0, 0) }, -2, -2)
                    setOnClickListener {
                        Ride.face = f.first; if (!linked) say("The display gets it when it links.")
                        val page = frame.findViewWithTag<ScrollView>("page")?.scrollY ?: 0
                        go(At.FACES); frame.post { frame.findViewWithTag<ScrollView>("page")?.scrollTo(0, page) }
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = ui.dp(12) })
                if (two.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = ui.dp(12) })
            }
        }
        return page(null, ui.header("Main screen", { up() }, link()), ui.col(12, *rows.toTypedArray()),
            ui.text("Bright ones, like Cream, are easier to read in the sun but warm the display more.", 16, DIM).apply { setLineSpacing(0f, 1.12f) })
    }

    private fun watch(): View {
        val info = ui.text("", 17, DIM); live.add { info.text = if (linked) "${heat()}, ${charge()}${if (Ride.dial.plugged) ", charging" else ""}" else "Not linked" }
        val top = ui.row().apply {
            addView(dial(118), ui.dp(118), ui.dp(118))
            addView(ui.col(8, ui.text("Handlebar display", 19), info, ui.button("Show a demo turn", back = PANEL2, height = 44, size = 17) { testTurn() }), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(18) })
        }
        val near = ui.text("${Ride.arrowAt} m", 18)
        return page(null, ui.header("Display", end = link()), top, ui.list(
            ui.item(if (Ride.always()) Icons.CHECK else Icons.BARS, "Record every ride", if (Ride.always()) "Even with this app closed" else "Now only after you open this app",
                if (Ride.always()) null else ui.button("Allow", height = 44, size = 17) { askAlways() }, if (Ride.always()) GREEN else RED),
            ui.item(Icons.RIDE, "Open by itself", "When the bike powers up", ui.toggle("Open by itself", Ride.opens) { Ride.opens = it }),
            ui.item(Icons.WATCH, "Main screen", "Shown when there is no navigation", ui.text(Faces.name(Ride.face), 18)) { go(At.FACES) },
            ui.item(Icons.MAP, "Map between turns", "Arrow takes over near the turn", ui.toggle("Map between turns", Ride.view != "arrow") { Ride.view = if (it) "auto" else "arrow" }),
            ui.item(Icons.PIN, "Switch to arrow at", "300 m is about 20 seconds at 50 km/h", near) {
                val m = arrayOf(150, 200, 300, 400, 500)
                AlertDialog.Builder(this).setTitle("Switch to arrow at").setItems(m.map { "$it m" }.toTypedArray()) { _, i -> Ride.arrowAt = m[i]; near.text = "${m[i]} m" }.show()
            },
            ui.item(Icons.WARN, "Warn before bumps", "Only ones felt on an earlier ride", ui.toggle("Warn before bumps", Ride.warns) { Ride.warns = it }),
            ui.item(Icons.WARN, "Heat guard", "Warns and rests the screen at 45°", ui.text("Always on", 17, DIM)),
            ui.item(Icons.CHECK, "Tests", "Checks for the first rides, and the logs", IconView(this, Icons.NEXT, DIM).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)) }) { startActivity(Intent(this, TestsActivity::class.java)) }),
            ui.text("Back button on the main screen:\nOnce: the next card. Pump, home, music, save this spot.\nTwice: do what the card is for. Show the way, next song, save.\nThree times: mark a bad spot, to be warned next time.\n\nWhile navigating:\nOnce: swap map and arrow.\nTwice: cards about the ride.", 16, DIM))
    }

    /** Android shows its own page for this; the choice there is the rider's. */
    private fun askAlways() {
        if (!Ride.allowed()) return requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        AlertDialog.Builder(this).setTitle("Record every ride").setMessage("On the next page, choose \"${packageManager.backgroundPermissionOptionLabel}\".\n\nYour position is read only while the bike is on or a ride is running. It never leaves this phone.")
            .setPositiveButton("Next") { _, _ -> requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3) }.setNegativeButton("Not now", null).show()
    }

    /** A made-up turn on a real street, about 45 seconds. */
    private fun testTurn() {
        val b = bridge ?: return say("Allow Bluetooth first.")
        if (testing || MapsListener.current != null) return say("A ride is already showing.")
        if (!b.linked) say("The display is not linked, so only the phone shows it.")
        testing = true
        say("Demo turn starting. Press Back on the display to swap map and arrow.")
        Ride.demo { shown -> if (shown) testing = false else arrowTurn(b) }
    }

    /** Without a map: only the arrow, counting down. */
    private fun arrowTurn(b: BridgeService) {
        val steps = listOf(320, 280, 240, 200, 160, 120, 80, 40, 10)
        steps.forEachIndexed { i, m -> handler.postDelayed({
            if (MapsListener.current == null) b.sendNav(mapOf("id" to "test${System.currentTimeMillis()}", "arrow" to "right", "distance" to "$m m", "road" to "Test Road"))
            if (m == 200) Ride.showBumpUntil = SystemClock.elapsedRealtime() + 4_000 }, i * 1_200L) }
        handler.postDelayed({ testing = false; if (MapsListener.current == null) b.endNav() }, steps.size * 1_200L + 1_500)
    }
}
