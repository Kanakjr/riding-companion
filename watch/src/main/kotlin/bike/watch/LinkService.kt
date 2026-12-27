package bike.watch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import bike.shared.Msg
import bike.shared.Road

/** Keeps the link and the logging alive whether or not the screen is showing. */
class LinkService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var ble: BleClient
    private var wake: PowerManager.WakeLock? = null
    private var started = false
    private var sentId = 0L
    private var sentAt = 0L
    private var ticks = 0
    private lateinit var road: RoadSense
    private var restAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Journal.init(this)
        foreground()
        if (!started) {
            started = true
            begin()
        } else used()
        if (intent?.getBooleanExtra("booted", false) == true) {
            // Give the system a moment to finish starting before trying to take the screen.
            handler.postDelayed({ SelfStart.armJob(this); if (SelfStart.method(this) != "job") SelfStart.attempt(this, "boot") }, 3_000)
        }
        return START_STICKY
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("link", "Phone link", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "link")
            .setSmallIcon(R.drawable.icon_note)
            .setContentTitle("Bike companion").setContentText("Linked to your phone")
            .setContentIntent(open).setOngoing(true).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun begin() {
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bike:link").apply { setReferenceCounted(false); acquire() }
        road = RoadSense(this)
        State.asleep = false; State.onUse = { used() }; State.onAsk = { ble.send(Msg.of("btn", "what" to it)) }; stay(OPEN_MS)
        PowerSaver.off(this)                   // left on by a restart while asleep
        ble = BleClient(this, ::onMsg, ::onReady)
        Journal.onNew = { handler.post { flush() } }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        registerReceiver(system, filter)
        Journal.add("service_start", "model" to Build.MODEL, "sdk" to Build.VERSION.SDK_INT,
            "build" to Build.DISPLAY, "powerSave" to getSystemService(PowerManager::class.java).isPowerSaveMode)
        ble.start()
        handler.post(tick)
    }

    override fun onDestroy() {
        Journal.add("service_stop")
        Journal.onNew = {}
        State.onUse = {}; State.onAsk = {}
        road.update(false, false)
        handler.removeCallbacksAndMessages(null)
        ble.stop()
        unregisterReceiver(system)
        wake?.release()
        super.onDestroy()
    }

    private val system = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> battery(intent)
                Intent.ACTION_POWER_CONNECTED -> {
                    used()
                    Journal.add("power_connected")
                    // At once: Samsung freezes a sleeping app again within a second of power, for about 10 s. In front it cannot.
                    if (SelfStart.method(context) != "job") SelfStart.attempt(context, "power")
                }
                Intent.ACTION_POWER_DISCONNECTED -> { used(OFF_MS); Journal.add("power_disconnected"); State.unpluggedAt = SystemClock.elapsedRealtime(); SelfStart.armJob(context) }
                Intent.ACTION_SCREEN_ON -> Journal.add("screen_on")
                Intent.ACTION_SCREEN_OFF -> { Journal.add("screen_off"); SelfStart.screenOff(context) }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ->
                    Journal.add("power_save", "on" to getSystemService(PowerManager::class.java).isPowerSaveMode)
                // Samsung keeps power saving through a restart, even on the charger, and then starts us minutes late.
                Intent.ACTION_SHUTDOWN -> { PowerSaver.off(context); Journal.add("shutdown", "level" to State.level) }
            }
        }
    }

    private fun battery(i: Intent) {
        State.tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        State.level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        State.plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (State.plugged && State.asleep) used()
        // Checked on every battery report, not just the one-minute sample.
        if (State.tempC >= 45.0 && !State.hot) {
            State.hot = true
            sample("limit")
            getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 300, 600, 300, 600), -1))
        } else if (State.tempC < 44.0) State.hot = false
        State.changed()
    }

    private fun sample(why: String) {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val cr = contentResolver
        Journal.add("sample", "why" to why,
            "temp" to i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0,
            "level" to State.level,
            "status" to i.getIntExtra(BatteryManager.EXTRA_STATUS, 0),
            "plugged" to i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
            "brightness" to Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -1),
            "brightnessAuto" to (Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1),
            "screenOn" to getSystemService(PowerManager::class.java).isInteractive)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (ticks % 60 == 2) sample("minute")
            if (ticks % 60 == 5) {
                val interactive = getSystemService(PowerManager::class.java).isInteractive
                Journal.add("beat", "resumed" to State.resumed, "focus" to State.focused,
                    "interactive" to interactive, "plugged" to State.plugged, "level" to State.level)
                // Survives a flat battery; read again at the next boot.
                getSharedPreferences("alive", MODE_PRIVATE).edit()
                    .putLong("at", System.currentTimeMillis()).putInt("level", State.level).apply()
            }
            ticks++
            flush()
            val now = SystemClock.elapsedRealtime()
            val moving = State.moving(30_000)
            road.update(State.plugged || moving, moving)
            // No power but a turn on screen: the charger came loose, unless the phone knows we have stood still for minutes.
            val stood = now - State.kmhAt < 10_000 && !State.moving(5 * 60_000)
            if (State.plugged || State.navId != null && now - State.heardAt < 60_000 && !stood) stay(OFF_MS) else if (moving) stay(5_000)
            if (now > restAt) return sleep()
            handler.postDelayed(this, 1_000)
        }
    }

    /** The bike is off and nobody is looking. Only the charger or opening the app ends this. */
    private fun sleep() {
        State.asleep = true
        Journal.add("sleep", "level" to State.level)
        road.update(false, false)
        ble.stop()
        State.changed()
        PowerSaver.on(this)
        wake?.release()
    }

    private fun stay(ms: Long) { restAt = maxOf(restAt, SystemClock.elapsedRealtime() + ms) }

    private fun used(ms: Long = OPEN_MS) {
        stay(ms)
        if (!State.asleep || !started) return
        wake?.acquire()
        State.asleep = false
        PowerSaver.off(this)
        Journal.add("awake", "level" to State.level)
        ble.start()
        handler.removeCallbacks(tick); handler.post(tick)
        State.changed()
    }

    private fun onReady() {
        ble.send(Msg.of("hello", "gen" to Journal.gen, "wt" to System.currentTimeMillis(),
            "el" to SystemClock.elapsedRealtime(), "bc" to Journal.bootCount,
            "model" to Build.MODEL, "sdk" to Build.VERSION.SDK_INT, "build" to Build.DISPLAY, "maps" to 1, "mtu" to ble.mtu,
            "overlay" to Settings.canDrawOverlays(this), "fsiAllowed" to SelfStart.canFullScreen(this),
            "nearby" to (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)))
        sentId = 0
        flush()
    }

    /** One journal line in flight at a time; sent again if the phone does not confirm it. */
    private fun flush() {
        if (!::ble.isInitialized || !ble.ready) return
        val next = Journal.pending() ?: return
        val id = next.long("id") ?: return
        val now = SystemClock.elapsedRealtime()
        if (id == sentId && now - sentAt < 4_000) return
        sentId = id; sentAt = now
        ble.send(next.with("gen" to Journal.gen))
    }

    /** For the next start, before the phone answers. */
    private fun keepFace(f: String) = getSharedPreferences("look", MODE_PRIVATE).edit().putString("face", f).apply()

    private fun onMsg(m: Msg) {
        State.heardAt = SystemClock.elapsedRealtime()
        if (m.type == "cfg") {
            m["self"]?.let { SelfStart.setOn(this, it == "true") }
            m["face"]?.let { keepFace(it) }
        }
        ble.busy(m.type == "map")
        if (m.type == "said") getSystemService(Vibrator::class.java).vibrate(if (m.bool("ok")) VibrationEffect.createWaveform(longArrayOf(0, 70, 90, 70), -1) else VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
        if (State.take(m)) { State.changed(); return }
        when (m.type) {
            "c" -> {
                State.speed(m["kmh"]?.toFloatOrNull()); State.bump(m.bool("bump"))
                State.counter = m.long("n") ?: 0
                SelfStart.setMethod(this, m["method"] ?: SelfStart.method(this))
                val el = SystemClock.elapsedRealtime()
                ble.send(Msg.of("p", "n" to State.counter, "wt" to System.currentTimeMillis(),
                    "temp" to State.tempC, "level" to State.level, "plugged" to State.plugged,
                    "icon" to State.iconKey, "map" to State.pack?.id,
                    "shake" to road.shaking, "road" to road.take().takeIf { it.isNotEmpty() }?.let { Road.pack(it, el * 1_000_000) }))
            }
            "ack" -> { m.long("id")?.let { Journal.ack(it) }; flush() }
            "sample_now" -> sample("start")
        }
        State.changed()
    }

    companion object {
        private const val OFF_MS = 30_000L       // after the power goes; a loose contact is back sooner
        private const val OPEN_MS = 90_000L      // after the app is opened or tapped by hand

        fun start(context: Context, booted: Boolean = false) {
            Journal.init(context)
            if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
                Journal.add("service_not_started", "why" to "Nearby devices not allowed", "booted" to booted)
                return
            }
            try {
                context.startForegroundService(Intent(context, LinkService::class.java).putExtra("booted", booted))
            } catch (e: Exception) {
                Journal.add("service_start_failed", "error" to e.toString(), "booted" to booted)
            }
        }
    }
}
