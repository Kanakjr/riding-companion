package bike.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import bike.shared.Msg
import bike.shared.Nav
import bike.shared.Verdicts

class BridgeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var server: GattServer
    lateinit var newer: NewerWatch; private set
    private var wake: PowerManager.WakeLock? = null
    private var counter = 0L
    private var lastPong = 0L
    private var lastPongWall = 0L
    private var offset = 0L                 // phone clock minus watch clock
    private var watchEl = 0L
    private var watchBoot = -1
    private var watchElAt = 0L
    private var up = false
    private var iconSentAt = 0L
    private var warned = false
    private val seen = HashSet<String>()

    var temp: Double? = null; private set
    var level: Int? = null; private set
    var watchInfo = "not seen yet"; private set
    var overlay: Boolean? = null; private set
    private var takesMaps = false          // an older watch app must not be sent maps it cannot use
    var replyAt = 0L; private set
    val linked get() = up
    val count get() = counter
    val problem get() = server.problem

    private val prefs by lazy { getSharedPreferences("bridge", Context.MODE_PRIVATE) }
    var method: String
        get() = prefs.getString("method", "direct")!!
        set(v) { prefs.edit().putString("method", v).apply(); Events.add("method_chosen", "method" to v) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Ride.init(this)
        for (e in Events.list) if (e["src"] == "watch") seen.add("${e["gen"]}/${e["id"]}")
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bridge", "Display link", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("heat", "Heat warning", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        note = Notification.Builder(this, "bridge")
            .setSmallIcon(R.drawable.icon_note).setContentTitle("Bike companion")
            .setContentText("Talking to the handlebar display").setContentIntent(open).setOngoing(true).build()
        // With "Allow all the time" the ride can be followed without opening the app first.
        if (!Ride.always() || !show(true)) show(false)
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bike:bridge").apply { setReferenceCounted(false) }
        server = GattServer(this, ::onMsg, ::onLink)
        newer = NewerWatch(this).also { it.start() }
        registerReceiver(radio, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED))
        Events.add("service_start", "model" to Build.MODEL, "sdk" to Build.VERSION.SDK_INT, "build" to Build.DISPLAY)
        instance = this
        handler.post(tick)
    }

    private var note: Notification? = null

    /** The slow idle turn could miss Bluetooth going off and on again. */
    private val radio = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1)) {
                android.bluetooth.BluetoothAdapter.STATE_OFF -> { server.close(); poke() }
                android.bluetooth.BluetoothAdapter.STATE_ON -> poke()
            }
        }
    }

    /** Location is only allowed when the app itself is open, so it is added then and kept for the ride. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("open", false) == true && Ride.allowed()) show(true)
        poke()
        return START_STICKY
    }

    override fun onDestroy() {
        instance = null
        unregisterReceiver(radio)
        handler.removeCallbacksAndMessages(null)
        server.close()
        newer.stop()
        wake?.release()
        Events.add("service_stop")
        super.onDestroy()
    }

    private fun show(location: Boolean) = try {
        startForeground(1, note!!, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or if (location) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        true
    } catch (e: Exception) { Events.add("location_error", "error" to e.toString()); false }

    /** Something changed: run now, not at the next slow turn. */
    fun poke() { handler.removeCallbacks(tick); handler.post(tick) }

    private var linkedAt = -3_600_000L
    /** The bike is around: linked, or was a short while ago. */
    val near get() = server.watch != null || SystemClock.elapsedRealtime() - linkedAt < 10 * 60_000

    private fun onLink(connected: Boolean, why: String) {
        linkedAt = SystemClock.elapsedRealtime()
        poke()
        if (connected) lastPong = SystemClock.elapsedRealtime()
        else setUp(false, why)
    }

    private fun setUp(now: Boolean, why: String, at: Long = System.currentTimeMillis()) {
        if (up == now) return
        up = now
        Events.put(Msg.of(if (now) "link_up" else "link_down", "t" to at, "src" to "phone", "why" to why))
    }

    private var ticks = 0
    private val tick = object : Runnable {
        override fun run() {
            if (!server.open()) setUp(false, server.problem)
            else if (getSystemService(android.bluetooth.BluetoothManager::class.java).adapter?.isEnabled != true) server.close()
            val now = SystemClock.elapsedRealtime()
            if (server.watch != null) {
                // Down after 5 s without a reply, dated from the last reply heard.
                if (up && now - lastPong > 5_000) setUp(false, "no reply", lastPongWall)
                if (now - lastPong > 8_000) server.silent()
                else { if (now - lastPong > 3_000 && !server.advertising) server.advertise(); server.send(Msg.of("c", "n" to ++counter, "method" to method, "kmh" to Ride.kmh(), "bump" to Ride.bump().takeIf { it })) }
            } else if (ticks % 30 == 29) server.advertise()
            if (ticks++ % 5 == 0) { newer.poll(); Maps.poll() }
            Ride.tick(up)
            // With the bike off the phone may sleep; the radio still answers when the watch comes back, and that wakes us.
            val busy = server.watch != null || Rides.now != null || Ride.riding && near
            if (busy != (wake?.isHeld == true)) if (busy) wake?.acquire() else wake?.release()
            handler.removeCallbacks(this)          // losing the link above may have asked for a turn of its own
            handler.postDelayed(this, if (busy || Ride.visible) 1_000 else 10_000)
        }
    }

    private fun onMsg(m: Msg) {
        val now = System.currentTimeMillis()
        when (m.type) {
            "p" -> {
                m.long("wt")?.let { offset = now - it }
                lastPong = SystemClock.elapsedRealtime(); lastPongWall = now
                temp = m["temp"]?.toDoubleOrNull(); level = m.int("level"); replyAt = now
                Ride.dial.also { d ->
                    if (d.plugged && !m.bool("plugged")) d.unpluggedAt = lastPong
                    d.plugged = m.bool("plugged"); d.level = level ?: 0
                    d.hot = (temp ?: 0.0).let { if (d.hot) it >= 44 else it >= 45 }
                }
                Parked.power(Ride.dial.plugged)
                temp?.let(Rides::heat)
                Ride.watchMap(m.int("map"))
                setUp(true, "reply")
                Ride.shaking = m["shake"]?.let { it == "true" }
                m["road"]?.let(Roads::felt)
                val soak = Events.soak
                if (soak?.type == "soak_start" && now - (soak.long("t") ?: 0) <= Verdicts.SOAK_MS + 2_000) {
                    Events.put(Msg.of("pong", "t" to now, "src" to "phone", "n" to m["n"]))
                }
                heat()
                MapsListener.current?.let { nav ->
                    if (nav["iconKey"] != null && nav["arrow"] !in Nav.DRAWN && m["icon"] != nav["iconKey"] && lastPong - iconSentAt > 5_000) sendNav(nav)
                }
            }
            "btn" -> Ride.button(m["what"])
            "hello" -> {
                m.long("wt")?.let { offset = now - it }
                watchEl = m.long("el") ?: 0; watchBoot = m.int("bc") ?: -1; watchElAt = now
                lastPong = SystemClock.elapsedRealtime()
                watchInfo = "${m["model"]} · Android API ${m["sdk"]} · overlay ${m["overlay"]} · full-screen ${m["fsiAllowed"]}"
                Events.add("watch_hello", "model" to m["model"], "sdk" to m["sdk"], "build" to m["build"],
                    "overlay" to m["overlay"], "fsiAllowed" to m["fsiAllowed"])
                server.send(Msg.of("c", "n" to counter, "method" to method))
                overlay = m.bool("overlay"); takesMaps = m.int("maps") == 1; m.int("mtu")?.let(server::packetSize); Ride.hello()
            }
            else -> {   // a journal line from the watch
                val id = m["id"] ?: return
                if (seen.add("${m["gen"]}/$id")) {
                    // Use the time since watch boot when we can: its clock may be wrong after running flat.
                    val t = if (m.int("bc") == watchBoot && m.long("el") != null) watchElAt - (watchEl - m.long("el")!!)
                    else (m.long("wt") ?: now) + offset
                    Events.put(m.with("t" to t, "src" to "watch"))
                }
                server.send(Msg.of("ack", "id" to id))
            }
        }
    }

    private fun heat() {
        val c = temp ?: return
        if (c >= 45.0 && !warned) {
            warned = true
            Events.add("heat_warning", "temp" to c)
            getSystemService(NotificationManager::class.java).notify(2, Notification.Builder(this, "heat")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("STOP: display battery $c °C")
                .setContentText("Take the display off the charger and out of the sun.").build())
            getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 300, 800, 300, 800), -1))
        } else if (c < 44.0) warned = false
    }

    fun sendNav(nav: Map<String, String>) {
        if (wake?.isHeld != true) poke()
        out(Msg("nav", nav - "icon"), true)
        val data = nav["icon"]?.takeIf { nav["arrow"] !in Nav.DRAWN } ?: return
        iconSentAt = SystemClock.elapsedRealtime()
        out(Msg.of("icon", "key" to nav["iconKey"], "data" to data), true)
    }

    fun endNav() = out(Msg("navend"), true)

    /** [copy] also shows it on the phone's own dial. */
    fun out(m: Msg, copy: Boolean = false) { if (copy) { Ride.dial.take(m); Ride.dial.changed() }
        if (takesMaps || m.type !in setOf("pos", "map", "mapend")) server.send(m)
    }
    fun outMap(parts: List<Msg>) { if (takesMaps) server.sendSlow(parts) }
    val wantsMap get() = takesMaps
    val mapLeft get() = server.slowLeft
    fun retry() { server.close(); server.open() }
    fun sampleNow() = server.send(Msg("sample_now"))

    companion object {
        var instance: BridgeService? = null; private set
        /** Call with the app open. */
        fun start(context: Context) = context.startForegroundService(Intent(context, BridgeService::class.java).putExtra("open", true))
    }
}
