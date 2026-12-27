package bike.watch

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/** The ways we are allowed to try to open our own screen, one at a time so we know which worked. */
object SelfStart {
    val METHODS = listOf("direct", "fullscreen", "job")
    private const val JOB_ID = 7
    private const val SETTLE_MS = 10_000L   // longer than the watch takes to put its own screen to sleep
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Attempt? = null
    private var interactive: () -> Boolean = { true }

    private data class Attempt(val token: Long, val trigger: String, val method: String, val overlay: Boolean,
                               var opened: Boolean = false)

    private val reopened = ArrayDeque<Long>()

    private fun prefs(c: Context) = c.getSharedPreferences("start", Context.MODE_PRIVATE)
    fun method(c: Context) = prefs(c).getString("method", "direct")!!

    /** "Open by itself" on the phone. */
    fun on(c: Context) = prefs(c).getBoolean("on", true)
    fun setOn(c: Context, on: Boolean) { if (on != on(c)) { prefs(c).edit().putBoolean("on", on).commit(); Journal.add("self_open", "on" to on) } }

    fun setMethod(c: Context, m: String) {
        if (m !in METHODS || m == method(c)) return
        prefs(c).edit().putString("method", m).commit()
        Journal.add("start_method", "method" to m)
        // Arming while on the charger would fire at once, with nothing plugged in. It arms on unplug.
        if (!State.plugged || m != "job") armJob(c)
    }

    /** A charging-constrained job that survives restarts. Only armed while "job" is selected. */
    fun armJob(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (method(c) != "job") { js.cancel(JOB_ID); return }
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, ChargeJob::class.java))
            .setRequiresCharging(true).setPersisted(true).build())
    }

    fun canFullScreen(c: Context) = Build.VERSION.SDK_INT < 34 ||
        c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun attempt(c: Context, trigger: String) {
        if (!on(c)) return
        val method = method(c)
        val overlay = Settings.canDrawOverlays(c)
        val context = arrayOf<Pair<String, Any?>>(
            "trigger" to trigger, "method" to method, "overlay" to overlay,
            "fsiAllowed" to canFullScreen(c),
            "locked" to c.getSystemService(KeyguardManager::class.java).isDeviceLocked,
            "interactive" to c.getSystemService(PowerManager::class.java).isInteractive,
            "uptimeS" to SystemClock.elapsedRealtime() / 1000)
        if (State.resumed) { Journal.add("start_skipped", *context); return }
        val power = c.applicationContext.getSystemService(PowerManager::class.java)
        interactive = { power.isInteractive }
        val a = Attempt(SystemClock.elapsedRealtime(), trigger, method, overlay)
        pending = a
        Journal.add("start_attempt", *context)
        val open = openIntent(c, a.token)
        try {
            if (method == "fullscreen") fullScreen(c, open) else c.startActivity(open)
        } catch (e: Exception) {
            Journal.add("start_error", "error" to e.toString())
        }
        handler.postDelayed({
            if (pending?.token != a.token || a.opened) return@postDelayed
            c.getSystemService(NotificationManager::class.java).cancel(2)
            finish(a, opened = false, stayed = false)
        }, 30_000)
    }

    /** Called when the screen comes to the front; counts only if our own attempt brought it there. */
    fun arrived(token: Long) {
        val a = pending ?: return
        if (a.token != token || a.opened) return
        a.opened = true
        handler.postDelayed({
            val stayed = State.resumed && State.focused && interactive()
            finish(a, opened = true, stayed = stayed)
        }, SETTLE_MS)
    }

    private fun openIntent(c: Context, token: Long) = Intent(c, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("token", token)

    /**
     * About 3.5 s after a charger is connected with the screen already on, the watch puts its screen to
     * sleep over us. On the charger the app belongs in front, so open it again, at most 3 times in 30 s.
     */
    fun screenOff(c: Context) {
        if (!on(c) || !State.plugged || !Settings.canDrawOverlays(c)) return
        handler.postDelayed({
            val now = SystemClock.elapsedRealtime()
            val awake = c.getSystemService(PowerManager::class.java).isInteractive
            if (!State.plugged || (awake && State.resumed)) return@postDelayed
            while (reopened.isNotEmpty() && now - reopened.first() > 30_000) reopened.removeFirst()
            if (reopened.size >= 3) { Journal.add("reopen_limit"); return@postDelayed }
            reopened.addLast(now)
            Journal.add("reopen", "n" to reopened.size)
            try { c.startActivity(openIntent(c, 0)) } catch (e: Exception) { Journal.add("start_error", "error" to e.toString()) }
        }, 700)
    }

    private fun finish(a: Attempt, opened: Boolean, stayed: Boolean) {
        if (pending?.token == a.token) pending = null
        Journal.add("start_result", "trigger" to a.trigger, "method" to a.method, "overlay" to a.overlay,
            "opened" to opened, "stayed" to stayed, "ok" to (opened && stayed))
    }

    private fun fullScreen(c: Context, open: Intent) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("start", "Self start", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(c, 2, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.cancel(2)
        nm.notify(2, Notification.Builder(c, "start")
            .setSmallIcon(R.drawable.icon_note)
            .setContentTitle("Bike companion").setContentText("Opening")
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(pi).setFullScreenIntent(pi, true).setAutoCancel(true).build())
    }
}

class ChargeJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Journal.init(this)
        val trigger = if (SystemClock.elapsedRealtime() < 180_000) "boot" else "power"
        LinkService.start(this)
        SelfStart.attempt(this, trigger)
        return false
    }

    override fun onStopJob(params: JobParameters) = false
}
