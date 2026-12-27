package bike.phone

import android.content.Context
import android.util.Log
import bike.shared.Msg
import java.io.File

/** The one log everything is judged from. Main thread only. */
object Events {
    private lateinit var file: File
    lateinit var dir: File; private set
    val list = ArrayList<Msg>()

    fun init(context: Context) {
        if (::file.isInitialized) return
        dir = context.filesDir
        file = File(dir, "events.log")
        if (file.exists()) file.forEachLine { l -> Msg.decode(l)?.let { list.add(it) } }
        soak = list.lastOrNull { it.type == "soak_start" || it.type == "soak_stop" }
    }

    fun add(type: String, vararg fields: Pair<String, Any?>) =
        put(Msg.of(type, "t" to System.currentTimeMillis(), "src" to "phone", *fields))

    /** The last start or stop of the half-hour link test; asked every second, so kept at hand. */
    var soak: Msg? = null; private set

    fun put(m: Msg) {
        list.add(m)
        if (m.type == "soak_start" || m.type == "soak_stop") soak = m
        file.appendText(m.encode() + "\n")
        if (m.type != "pong" && m.type != "beat") Log.i("bike", m.encode())
    }

    /** Starts a new log. The old files are renamed, never deleted. */
    fun archive() {
        val stamp = System.currentTimeMillis()
        for (name in listOf("events.log", "maps-dump.txt")) {
            val f = File(dir, name)
            if (f.exists()) f.renameTo(File(dir, "$stamp-$name"))
        }
        list.clear(); soak = null
    }
}
