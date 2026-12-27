package bike.watch

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import bike.shared.Msg
import java.io.File
import java.util.UUID

/**
 * Everything the watch saw, written to disk first and then handed to the phone one line at a
 * time, so nothing is lost while the link is down or across a flat battery. Main thread only.
 */
object Journal {
    private lateinit var file: File
    private lateinit var app: Context
    private val lines = ArrayList<Msg>()
    private var next = 1L
    var onNew: () -> Unit = {}

    private val prefs get() = app.getSharedPreferences("journal", Context.MODE_PRIVATE)
    val gen: String get() = prefs.getString("gen", "")!!
    val bootCount: Int get() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun init(context: Context) {
        if (::file.isInitialized) return
        app = context.applicationContext
        file = File(app.filesDir, "watch.log")
        if (prefs.getString("gen", null) == null) {
            prefs.edit().putString("gen", UUID.randomUUID().toString().take(8)).commit()
        }
        if (file.exists()) file.forEachLine { l -> Msg.decode(l)?.let { lines.add(it) } }
        next = maxOf(prefs.getLong("next", 1), (lines.lastOrNull()?.long("id") ?: 0) + 1)
        if (lines.size > 30_000) {
            val acked = prefs.getLong("acked", 0)
            lines.subList(0, lines.size - 10_000).removeAll { (it.long("id") ?: 0) <= acked }
            file.writeText(lines.joinToString("") { it.encode() + "\n" })
        }
    }

    fun add(type: String, vararg fields: Pair<String, Any?>) {
        val id = next++
        prefs.edit().putLong("next", next).apply()
        val m = Msg.of(type, *fields).with("id" to id, "wt" to System.currentTimeMillis(),
            "el" to SystemClock.elapsedRealtime(), "bc" to bootCount)
        lines.add(m)
        file.appendText(m.encode() + "\n")
        Log.i("bike", m.encode())
        onNew()
    }

    /** The oldest line the phone has not confirmed. */
    fun pending(): Msg? {
        val acked = prefs.getLong("acked", 0)
        var lo = 0; var hi = lines.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if ((lines[mid].long("id") ?: 0) <= acked) lo = mid + 1 else hi = mid
        }
        return lines.getOrNull(lo)
    }

    fun ack(id: Long) { prefs.edit().putLong("acked", id).apply() }
}
