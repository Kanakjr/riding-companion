package bike.watch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import bike.dial.DialView

/** Holds the dial. Long-press for setup and link details. */
class MainActivity : Activity() {
    private lateinit var dial: DialView
    private var shownNav: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Journal.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSharedPreferences("look", MODE_PRIVATE).getString("face", null)?.let { State.face = it }
        dial = DialView(this, State)
        dial.setOnClickListener { State.onUse(); swap() }
        dial.setOnLongClickListener { setup(); true }
        setContentView(dial)
        // This watch turns the button into Android's "go back" and never shows us the key itself.
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        demo(intent)
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
        val missing = permissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else LinkService.start(this)
    }

    private fun permissions() = buildList {
        if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
        else add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Map or arrow; between rides, the map or the main screen. False when there is nothing to swap to. */
    private fun swap(): Boolean {
        if (State.peeking) { State.nextCard(); if (State.peeking) State.onAsk("peek"); dial.update(); return true }
        if (State.navId == null && !State.mapReady) return false
        if (!State.mapReady) { State.say("No map", "Arrow only", false); dial.update(); return true }
        State.flipped = !State.flipped; dial.update()
        return true
    }

    // The Back button is ours while we are in front. Three times always marks a bad spot.
    // Navigating. Once: map or arrow. Twice: cards about the ride, and then each press shows the next.
    // Main screen. Once: the next card, and after the last the main screen again. Twice: what that card is for.
    // Being shown the way to a pump or home. Once: map or arrow. Twice: stop.
    // The watch keeps Home for itself, and that is the way out. It also keeps a hold of Back, for Samsung Pay.

    private fun back() {
        val now = android.os.SystemClock.elapsedRealtime()
        Journal.add("back", "gap" to (now - pressedAt).takeIf { pressedAt > 0 })
        // Two presses this close are one press that shook.
        if (now - pressedAt < 90) return
        pressedAt = now
        State.onUse()
        if (State.peeking && !State.atHome) { tick(); State.nextCard(); if (State.peeking) State.onAsk("peek"); dial.update(); return }
        if (presses == 0) {
            open = State.peeking
            if (open) State.holdCard()                 // it must not run out while we count
            // Ask now, so the cards are here by the time we know it was one press.
            else if (State.navId == null && !State.guided) { State.closeCards(); State.cards = emptyList() }
            if (State.navId == null && !State.guided && phone()) State.onAsk("peek")
        }
        // One, two or three; decided a moment after the last one.
        presses++; dial.removeCallbacks(count)
        if (presses == 3) count.run() else dial.postDelayed(count, NEXT_MS)
    }
    private var pressedAt = 0L
    private var open = false               // a card was showing at the first press

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()          // before Android 13

    private var presses = 0
    private val count = Runnable { val n = presses; presses = 0; when { n == 3 -> mark(); State.navId != null -> { if (n == 1) swap() else peek(); tick() }; else -> { home(n); tick() } } }

    private fun mark() { if (phone()) State.onAsk("mark") else { State.say("No phone", "Not marked", false); dial.update() } }

    private fun phone() = android.os.SystemClock.elapsedRealtime() - State.heardAt < DialView.STALE_MS

    /** The cards open when the phone has answered, or with only the clock when it does not. */
    private fun peek() {
        State.cards = emptyList()
        if (phone()) State.onAsk("peek")
        dial.postDelayed({ State.openCards(); dial.update() }, if (phone()) 250 else 0)
    }

    private fun home(n: Int) {
        val k = State.cards.getOrNull(State.card)
        when {
            open && k != null -> if (n == 1) State.nextCard() else State.onAsk("do:${k.kind}")
            State.guided -> if (n == 2) State.onAsk("stop") else if (State.mapReady && State.line) State.flipped = !State.flipped else State.say("No map", "Arrow only", false)
            else -> openHome(4)
        }
        dial.update()
    }

    /** The first card, as soon as the phone has answered. */
    private fun openHome(tries: Int) {
        if (State.navId != null) return
        if (State.cards.isNotEmpty()) State.openCards()
        else if (tries > 0 && phone()) { dial.postDelayed({ openHome(tries - 1) }, 200); return }
        else State.say("No phone", "Cards need it", false)
        dial.update()
    }

    private fun tick() = getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))

    override fun onUserLeaveHint() { super.onUserLeaveHint(); Journal.add("left") }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        // Notifications are optional; Bluetooth is not.
        val blocked = perms.indices.any { results[it] != PackageManager.PERMISSION_GRANTED && perms[it] != Manifest.permission.POST_NOTIFICATIONS }
        if (blocked) Toast.makeText(this, "Allow Nearby devices", Toast.LENGTH_LONG).show() else if (perms.isNotEmpty()) LinkService.start(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        demo(intent)
    }

    override fun onResume() {
        super.onResume()
        State.resumed = true
        State.onUse()
        Journal.add("ui_resume")
        val token = intent.getLongExtra("token", 0)
        if (token != 0L) { intent.removeExtra("token"); SelfStart.arrived(token) }
        State.onChange = ::render
        shownNav = null
        render()
    }

    override fun onPause() {
        State.resumed = false
        State.onChange = {}
        Journal.add("ui_pause")
        super.onPause()
    }

    override fun onStop() {
        Journal.add("ui_stop")
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        State.focused = hasFocus
        Journal.add(if (hasFocus) "focus_gained" else "focus_lost")
    }

    /** Pictures for checking the design on an emulator; debug builds only. */
    private fun demo(i: Intent) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val d = i.getStringExtra("demo")?.split('|') ?: return
        State.navId = "demo"; State.arrow = d[0]; State.distance = d.getOrNull(1)?.ifEmpty { null }; State.road = d.getOrNull(2)
        State.heardAt = android.os.SystemClock.elapsedRealtime() + if ("stale" in d) -60_000 else 600_000
        State.plugged = true
        // "feed" replays real messages from files/demo.txt, one map and then a ride.
        val f = java.io.File(filesDir, "demo.txt")
        if ("feed" in d && f.exists()) {
            val (first, ride) = f.readLines().mapNotNull(bike.shared.Msg::decode).partition { it.type != "pos" }
            first.forEach { State.take(it) }
            ride.forEachIndexed { n, m -> dial.postDelayed({ State.take(m); State.changed() }, n * 1_000L) }
        }
        State.hot = "hot" in d
        if ("idle" in d) State.navId = null
        if ("go" in d) { State.kmh = 45f; State.kmhAt = android.os.SystemClock.elapsedRealtime() + 600_000 }
    }

    private var keptOn = true

    private fun render() {
        if (keptOn == State.asleep) {
            keptOn = !State.asleep
            // Behind the watch face, a nudged handlebar lights the face and does not wake us. Power brings us back.
            if (!keptOn && SelfStart.on(this) && Settings.canDrawOverlays(this)) moveTaskToBack(true)
            if (keptOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        dial.update()
        val nav = State.navId
        if (nav != null && nav != shownNav && State.resumed) {
            shownNav = nav
            Journal.add("nav_shown", "nav" to nav, "picture" to (State.icon != null))
        }
    }

    private fun setup() {
        val items = arrayOf("Display over apps: ${yes(Settings.canDrawOverlays(this))}",
            "Full-screen notices: ${yes(SelfStart.canFullScreen(this))}", "Start method: ${SelfStart.method(this)}")
        AlertDialog.Builder(this).setTitle("${State.link} · ${State.counter} · ${State.tempC}° ${State.level}%").setItems(items) { _, i ->
            when (i) {
                0 -> open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                1 -> if (Build.VERSION.SDK_INT >= 34)
                    open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }.show()
    }

    private fun yes(b: Boolean) = if (b) "allowed" else "no"

    private fun open(i: Intent) {
        try { startActivity(i) } catch (e: Exception) {
            Journal.add("setting_missing", "action" to i.action)
            Toast.makeText(this, "Not on this watch. See README (adb).", Toast.LENGTH_LONG).show()
        }
    }

    private companion object { const val NEXT_MS = 350L }
}
