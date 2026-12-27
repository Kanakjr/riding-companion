package bike.phone

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import bike.shared.Verdicts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The bench tests, reached from Watch > Tests. */
class TestsActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var top: TextView
    private val cards = ArrayList<TextView>()
    private lateinit var column: LinearLayout
    private val permissions = arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) +
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()

    private val bridge get() = BridgeService.instance
    private val prefs by lazy { getSharedPreferences("bridge", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Events.init(this)
        setContentView(build())
        if (granted()) BridgeService.start(this) else requestPermissions(permissions, 1)
    }

    private fun granted() = permissions.take(2).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (granted()) BridgeService.start(this)
    }

    override fun onResume() { super.onResume(); handler.post(refresh) }
    override fun onPause() { handler.removeCallbacks(refresh); super.onPause() }

    private val refresh = object : Runnable {
        override fun run() { render(); handler.postDelayed(this, 1_000) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float = 14f, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(Color.BLACK)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        column.addView(this)
    }

    private fun button(text: String, parent: LinearLayout = column, action: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false
        setOnClickListener { action(); render() }
        parent.addView(this)
    }

    private fun row(vararg buttons: Pair<String, () -> Unit>) {
        val r = LinearLayout(this)
        column.addView(r)
        for ((t, a) in buttons) button(t, r, a)
    }

    private fun check(text: String) = CheckBox(this).apply { this.text = text; setTextColor(Color.BLACK); column.addView(this) }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint; inputType = type; setTextColor(Color.BLACK); setHintTextColor(Color.GRAY); column.addView(this)
    }

    private fun card() {
        val t = label("", 15f)
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        (t.layoutParams as LinearLayout.LayoutParams).apply { width = -1; topMargin = dp(20) }
        cards.add(t)
    }

    private fun build(): View {
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(40)) }
        top = label("", 14f)
        row("Permissions" to { requestPermissions(permissions, 1) },
            "Notification access" to { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        row("Pick newer watch" to { pickNewer() }, "Export logs" to { export() }, "New log" to { newLog() })

        card()
        row("Start 30-min run" to { startRun("soak", "newer" to if (bridge?.newer?.connected == true) "connected" else "unknown") },
            "Stop" to { stopRun("soak") })
        row("Newer watch stayed connected" to { Events.add("newer_answer", "stayed" to "yes") },
            "It dropped" to { Events.add("newer_answer", "stayed" to "no") })

        card()
        row("Start walk test" to { startRun("walk") }, "I'M BACK" to { Events.add("im_back") }, "Stop" to { stopRun("walk") })

        card()
        row("Start 30-min run" to { startRun("on") }, "Stop" to { stopRun("on") })
        val note = field("What did you see on the display? (optional)", InputType.TYPE_CLASS_TEXT)
        note.setText(prefs.getString("note", ""))
        button("Save note") { prefs.edit().putString("note", note.text.toString()).apply(); Events.add("note", "text" to note.text) }

        card()
        val air = field("Air temperature °C", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val sun = check("In the sun (unticked = indoors)")
        val charging = check("Charging")
        val hood = check("Hood on")
        val fan = check("Fan on")
        row("Start 45-min run" to {
            val a = air.text.toString().toDoubleOrNull()
            if (a == null) toast("Type the air temperature first") else {
                val label = listOf(if (sun.isChecked) "sun" else "indoors", if (charging.isChecked) "charging" else "not charging",
                    if (hood.isChecked) "hood" else "no hood", if (fan.isChecked) "fan" else "no fan").joinToString(", ")
                startRun("heat", "label" to "$label, air $a°C", "air" to a)
                bridge?.sampleNow()
            }
        }, "Stop" to { stopRun("heat") })

        card()
        label("Start method the display will try next:")
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val chosen = prefs.getString("method", "direct")
        for (m in listOf("direct", "fullscreen", "job")) {
            val b = RadioButton(this).apply { text = m; id = View.generateViewId(); setTextColor(Color.BLACK) }
            group.addView(b)
            if (m == chosen) group.check(b.id)
            b.setOnClickListener { bridge?.method = m }
        }
        column.addView(group)

        card()
        row("Send fake turn" to { fakeTurn() }, "Clear turn" to { MapsListener.current = null; bridge?.endNav() })

        card()
        button("Display is flat and now on the charger") { Events.add("flat_on_charger") }
        button("It did not come back (after 30 min)") { Events.add("flat_gave_up") }

        return ScrollView(this).apply { setBackgroundColor(Color.WHITE); fitsSystemWindows = true; addView(column) }
    }

    private fun startRun(name: String, vararg f: Pair<String, Any?>) {
        if (bridge == null) toast("Allow permissions first") else Events.add("${name}_start", *f)
    }

    private fun stopRun(name: String) = Events.add("${name}_stop")

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun fakeTurn() {
        val b = bridge ?: return toast("Allow permissions first")
        val nav = mapOf("id" to "fake${System.currentTimeMillis()}", "arrow" to listOf("left", "right", "straight", "uturn").random(),
            "distance" to "${(1..9).random() * 50} m", "road" to "Test Road")
        MapsListener.current = nav
        Events.add("fake_turn", "id" to nav["id"])
        b.sendNav(nav)
    }

    private fun pickNewer() {
        val watch = bridge?.newer ?: return toast("Allow permissions first")
        @Suppress("MissingPermission")
        val devices = watch.bonded()
        @Suppress("MissingPermission")
        val names = devices.map { it.name ?: it.address }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Which is your everyday watch?")
            .setItems(names) { _, i -> watch.choose(devices[i]) }.show()
    }

    private fun export() {
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,
                "bike-companion-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".zip"), 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != 2 || resultCode != RESULT_OK || uri == null) return
        try { Export.write(this, uri); toast("Exported") } catch (e: Exception) { toast("Export failed: ${e.message}") }
    }

    private fun newLog() {
        AlertDialog.Builder(this).setMessage("Start a new log? Results reset. The old log is kept and still exported.")
            .setPositiveButton("New log") { _, _ -> Events.archive() }.setNegativeButton("Cancel", null).show()
    }

    private fun render() {
        val b = bridge
        val listener = getSystemService(android.app.NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, MapsListener::class.java))
        val hot = (b?.temp ?: 0.0) >= Verdicts.STOP_C
        top.text = buildString {
            if (hot) appendLine("STOP. Display battery ${b?.temp} °C. Take it off the charger.")
            appendLine("Phone ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
            appendLine("Link: ${if (b?.linked == true) "LIVE, counter ${b.count}" else "down"} ${b?.problem.orEmpty()}")
            appendLine("Handlebar display: ${b?.watchInfo ?: "-"}")
            appendLine("Display battery: ${b?.temp ?: "-"} °C, ${b?.level ?: "-"}%")
            appendLine("Newer watch: ${b?.newer?.name ?: "not picked"} (" +
                when (b?.newer?.connected) { true -> "connected"; false -> "disconnected"; null -> "unknown" } + ")")
            append("Notification access: ${if (listener) "on" else "OFF"}")
        }
        top.setBackgroundColor(if (hot) Color.RED else Color.WHITE)
        val now = System.currentTimeMillis()
        Verdicts.all(Events.list, now).forEachIndexed { i, r ->
            cards[i].text = "${r.test}: ${r.status}\n${r.detail}"
            cards[i].setBackgroundColor(when (r.status) {
                Verdicts.Status.PASS -> 0xFFC8E6C9.toInt()
                Verdicts.Status.FAIL -> 0xFFFFCDD2.toInt()
                Verdicts.Status.INCONCLUSIVE -> 0xFFFFE0B2.toInt()
                Verdicts.Status.WAITING -> 0xFFEEEEEE.toInt()
            })
        }
    }
}
