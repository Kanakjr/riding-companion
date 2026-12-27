package bike.phone

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import bike.shared.Spot

/** The bike powers the watch, so power going away means the bike was switched off. Main thread only; kept on this phone. */
object Parked {
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("parked", Context.MODE_PRIVATE)
    private var power = false
    private var offAt = 0L                 // since boot; 0 when nothing is waiting
    private var offWall = 0L
    private var left: Location? = null
    private var asking = false

    fun init(c: Context) { app = c.applicationContext }

    /** Where and when, or null when the bike is on or was never left. */
    val spot: Spot? get() = if (power || !prefs.contains("lat")) null else Spot(Double.fromBits(prefs.getLong("lat", 0)), Double.fromBits(prefs.getLong("lon", 0)))
    val at get() = prefs.getLong("at", 0)

    /** From every reply of the watch. */
    fun power(on: Boolean) {
        if (on == power) return
        power = on
        Events.add(if (on) "bike_on" else "bike_off")
        if (on) offAt = 0
        else { offAt = SystemClock.elapsedRealtime(); offWall = System.currentTimeMillis(); left = Ride.here }
    }

    private var lostAt = 0L; private var lostWall = 0L; private var lostHere: Location? = null

    /** The watch went away without a word, flat or out of reach. After a while that counts as switched off, there and then. */
    fun linked(yes: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (yes || !power) lostAt = 0
        else if (lostAt == 0L) { lostAt = now; lostWall = System.currentTimeMillis(); lostHere = Ride.here }
        else if (now - lostAt > 180_000) { power(false); offAt = lostAt; offWall = lostWall; left = lostHere; lostAt = 0 }
    }

    /** Once a second or slower. [movedAt] is when we last went faster than walking. */
    fun tick(movedAt: Long) {
        if (offAt == 0L || asking) return
        val now = SystemClock.elapsedRealtime()
        // Still rolling: the charger came loose. Wait for the real stop.
        if (movedAt > offAt) { offAt = movedAt; offWall = System.currentTimeMillis() - (now - movedAt); left = Ride.here }
        if (now - offAt < 20_000) return
        // Taken off a charger at home: the bike has not gone anywhere since last time.
        if (movedAt == 0L || movedAt < prefs.getLong("el", 0) && prefs.getInt("boot", -1) == boot()) { offAt = 0; return }
        val l = left
        if (l != null && l.accuracy <= 40 && offAt - l.elapsedRealtimeNanos / 1_000_000 < 60_000) save(l) else ask()
    }

    /** No fresh position from the ride, so take one now; we cannot be far yet. */
    @SuppressLint("MissingPermission")
    private fun ask() {
        if (!Ride.allowed()) { offAt = 0; return }
        asking = true
        val m = app.getSystemService(LocationManager::class.java)
        val p = if (LocationManager.FUSED_PROVIDER in m.allProviders) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
        try { m.getCurrentLocation(p, null, app.mainExecutor) { l -> asking = false; if (l != null && offAt != 0L) save(l) else offAt = 0 } }
        catch (e: Exception) { asking = false; offAt = 0; Events.add("location_error", "error" to e.toString()) }
    }

    private fun save(l: Location) {
        prefs.edit().putLong("lat", l.latitude.toBits()).putLong("lon", l.longitude.toBits()).putLong("at", offWall)
            .putLong("el", SystemClock.elapsedRealtime()).putInt("boot", boot()).apply()
        offAt = 0; left = null
        Events.add("parked", "accuracy" to Math.round(l.accuracy))
    }

    private fun boot() = android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)
}
