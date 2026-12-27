package bike.watch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.Looper
import bike.shared.RoadFilter
import bike.shared.RoadSecond
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt

/**
 * Feels the road through the handlebar. While nothing shakes it only listens, at 10 readings a second; a
 * running engine or a moving bike turns on full speed. Seconds of road go to the phone in our replies, and
 * the raw readings stay in a file on the watch, so the filter can be tuned on real rides.
 */
class RoadSense(private val c: Context) : SensorEventListener {
    private enum class Mode { OFF, LISTEN, FULL }
    private val manager = c.getSystemService(SensorManager::class.java)
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var mode = Mode.OFF
    private val waiting = ArrayDeque<RoadSecond>()        // main thread
    @Volatile private var shookAt = -600_000L

    /** Engine on or moving, as far as the watch can feel. */
    val shaking get() = SystemClock.elapsedRealtime() - shookAt < 20_000

    /** Main thread, once a second. */
    fun update(on: Boolean, moving: Boolean) {
        val quiet = SystemClock.elapsedRealtime() - shookAt
        set(when {
            !on || sensor == null -> Mode.OFF
            moving || quiet < (if (mode == Mode.FULL) 60_000 else 5_000) -> Mode.FULL
            else -> Mode.LISTEN
        })
    }

    private fun set(m: Mode) {
        if (m == mode) return
        val was = mode
        mode = m
        manager.unregisterListener(this)
        if (thread == null) thread = HandlerThread("road").also { it.start(); worker = Handler(it.looper) }
        val w = worker!!
        w.post { finish(); full = m == Mode.FULL; calm.clear() }
        if (was == Mode.FULL || m == Mode.FULL) Journal.add("road_sense", "mode" to m.name, "name" to sensor?.name, "minUs" to sensor?.minDelay, "fifo" to sensor?.fifoMaxEventCount)
        // Readings come in bunches, so the processor wakes twice a second and not two hundred times.
        when (m) {
            Mode.FULL -> manager.registerListener(this, sensor, 5_000, 500_000, w)
            Mode.LISTEN -> manager.registerListener(this, sensor, 100_000, 2_000_000, w)
            Mode.OFF -> { waiting.clear(); thread?.quitSafely(); thread = null; worker = null }      // what is queued still runs
        }
    }

    /** The seconds not sent yet, at most ten. */
    fun take(): List<RoadSecond> = waiting.toList().also { waiting.clear() }

    // ---- worker thread from here

    private var full = false
    private val calm = ArrayList<Float>()
    private var filter: RoadFilter? = null
    private val first = ArrayList<Long>()
    private var out: DataOutputStream? = null
    private var written = 0L
    private var raw = ShortArray(400 * 3); private var rawN = 0; private var rawFrom = 0L; private var rawTo = 0L

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        calm.add(sqrt(x * x + y * y + z * z))
        if (calm.size >= if (full) 200 else 20) {
            val mean = calm.average(); val spread = sqrt(calm.sumOf { (it - mean) * (it - mean) } / calm.size)
            if (spread > SHAKE) shookAt = SystemClock.elapsedRealtime()
            calm.clear()
        }
        if (!full) return
        keep(e.timestamp, x, y, z)
        val f = filter
        if (f == null) {
            // Trust the clock on the readings, not the speed we asked for.
            first.add(e.timestamp)
            if (first.size < 200) return
            val hz = (first.size - 1) * 1e9 / (first.last() - first.first()).coerceAtLeast(1)
            first.clear()
            if (hz !in 45.0..600.0) return
            filter = RoadFilter(hz)
            main.post { Journal.add("road_speed", "hz" to Math.round(hz)) }
            return
        }
        f.add(e.timestamp, x, y, z)?.let { s -> main.post { waiting.addLast(s); while (waiting.size > 10) waiting.removeFirst() } }
    }

    /** One block is about a second: first and last time, count, then x y z in hundredths. */
    private fun keep(t: Long, x: Float, y: Float, z: Float) {
        if (rawN == 0) rawFrom = t
        fun put(v: Float) { raw[rawN++] = (v * 100).toInt().coerceIn(-32_768, 32_767).toShort() }
        put(x); put(y); put(z); rawTo = t
        if (rawN < raw.size && t - rawFrom < 1_000_000_000L) return
        try {
            val o = out ?: open() ?: return
            o.writeLong(rawFrom); o.writeLong(rawTo); o.writeShort(rawN / 3)
            for (i in 0 until rawN) o.writeShort(raw[i].toInt())
            written += 18 + rawN * 2
            if (written > FILE_MAX) finish()
        } catch (e: Exception) { finish() } finally { rawN = 0 }
    }

    private fun open(): DataOutputStream? {
        val dir = File(c.getExternalFilesDir(null) ?: return null, "road").apply { mkdirs() }
        // Oldest first out, only our own recordings.
        val old = dir.listFiles { f -> f.name.endsWith(".raw") }?.sortedBy { it.name }?.toMutableList() ?: mutableListOf()
        while (old.isNotEmpty() && old.sumOf { it.length() } > ALL_MAX) old.removeAt(0).delete()
        if (dir.usableSpace < 500_000_000) return null
        written = 0
        return DataOutputStream(BufferedOutputStream(FileOutputStream(File(dir, "${System.currentTimeMillis()}.raw")), 32_768)).also { o ->
            // Ties the readings' clock to the calendar.
            o.writeInt(0x524F4144); o.writeLong(System.currentTimeMillis()); o.writeLong(SystemClock.elapsedRealtimeNanos()); out = o
        }
    }

    private fun finish() {
        try { out?.close() } catch (_: Exception) {}
        out = null; filter = null; first.clear(); rawN = 0
    }

    companion object { private const val SHAKE = 0.2; private const val FILE_MAX = 20_000_000L; private const val ALL_MAX = 200_000_000L }
}
