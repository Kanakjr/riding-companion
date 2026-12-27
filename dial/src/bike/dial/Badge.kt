package bike.dial

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * The bike's name with an engine pulse around it: shown when the bike comes on and whenever there is no navigation.
 * It moves only for the first seconds; then it is a still picture,
 * because rings that never stopped cost half a processor core.
 */
class Badge(private val bold: Typeface, private val semi: Typeface) {
    private val mesh = Paint()
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var last = 0L
    private var beat = 0f
    private var wave = 0f

    /** [t] is seconds since the bike came on, [note] is a warning under the name. */
    fun draw(c: Canvas, t: Float, note: String?, scale: Float) {
        val now = SystemClock.elapsedRealtime()
        val live = 1 - smooth((t - STILL_S + 1.2f) / 1.2f)
        val dt = (now - last).coerceIn(0, 100) / 1_000f * live
        last = now
        beat = (beat + dt * 1.2f) % 1f
        wave = (wave + dt) % (20 * PI.toFloat())      // every ring speed is a multiple of 0.1, so this loops unseen

        // Two knocks to a beat, the second one softer.
        val thump = (exp(-5 * beat) + 0.35f * bell(beat, 0.32f, 0.07f)) * live
        val kick = bell(t, 1.15f, 0.4f)
        val on = smooth(t / 0.4f)
        val open = smooth((t - 0.5f) / 0.9f)
        val e = 2 + 6 * thump + 5 * (1 - live) + 24 * kick

        // Moves a little every minute so the bright name does not wear into the screen.
        val m = Calendar.getInstance().get(Calendar.MINUTE)
        c.save(); c.translate((m % 3 - 1) * 3f, (m / 3 % 3 - 1) * 3f)
        if (open > 0) {
            ring(c, 205 + 3 * thump, e * 0.7f, 11, 1.8f, open, 4f, DialView.ROAD)
            ring(c, 182 + 4 * thump, e * 0.9f, 9, -2.1f, open, 6f, DialView.IVORY)
            ring(c, 156 + 5 * thump, e, 7, 2.6f, open, 10f, DialView.RED)
        }
        val seed = on * (1 - smooth((t - 1.1f) / 0.35f))
        if (seed > 0) {
            fill.color = DialView.RED; fill.alpha = (255 * seed).toInt()
            c.drawCircle(225f, 225f, 14 + 16 * thump + 40 * smooth((t - 0.7f) / 0.6f), fill)
        }
        val name = smooth((t - 1.3f) / 0.6f)
        if (name > 0) {
            val pop = 1 + 0.22f * (1 - smooth((t - 1.3f) / 0.5f)) + 0.022f * thump
            c.scale(pop, pop, 225f, 225f)
            picture.alpha = (255 * name).toInt()
            c.drawBitmap(words(note, scale), null, box, picture)
        }
        c.restore()
    }

    // The words are drawn once and then only scaled: fresh letters at a new size every frame are costly.
    private var words: Bitmap? = null
    private var wordsOf: String? = null
    private val box = RectF(70f, 130f, 380f, 360f)

    private fun words(note: String?, scale: Float): Bitmap {
        val key = "$note|$scale"
        words?.let { if (key == wordsOf) return it }
        val b = Bitmap.createBitmap((box.width() * scale).toInt(), (box.height() * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.scale(scale, scale); c.translate(-box.left, -box.top)
        word(c, "XSR", 244f, 116f, DialView.IVORY, bold)
        word(c, "155", 304f, 62f, DialView.RED, bold)
        if (note != null) word(c, note, 344f, 32f, DialView.AMBER, semi)
        words = b; wordsOf = key
        return b
    }

    private fun word(c: Canvas, s: String, y: Float, size: Float, colour: Int, face: Typeface) {
        fill.typeface = face; fill.textSize = size; fill.color = colour
        c.drawText(s, 225f, y, fill)
    }

    // Each ring is one strip of triangles with a soft edge on both sides. The graphics chip draws it directly;
    // a stroked path that changes shape every frame kept a whole processor core busy.
    private val points = FloatArray((STEPS + 1) * 4 * 2)
    private val colours = IntArray((STEPS + 1) * 4)
    private val order = ShortArray(STEPS * 3 * 6).also { o ->
        var k = 0
        for (i in 0 until STEPS) for (b in 0 until 3) {
            val a = i * 4 + b
            for (v in intArrayOf(a, a + 1, a + 4, a + 1, a + 5, a + 4)) o[k++] = v.toShort()
        }
    }
    private val radius = FloatArray(STEPS)

    private fun ring(c: Canvas, base: Float, amp: Float, n: Int, speed: Float, open: Float, w: Float, colour: Int) {
        for (i in 0 until STEPS) {
            val a = i * STEP
            radius[i] = max((base + amp * sin(a * n + wave * speed) * sin(a * 3 - wave * 1.7f)) * open, 0f)
        }
        val clear = colour and 0xFFFFFF
        for (i in 0..STEPS) {
            val k = i % STEPS; val r = radius[k]
            // Widen across the slope, so the line stays equally thick where it climbs.
            val slope = (radius[(k + 1) % STEPS] - radius[(k + STEPS - 1) % STEPS]) / (2 * STEP)
            val len = max(hypot(r, slope), 0.01f)
            val nx = (r * SIN[k] - slope * COS[k]) / len; val ny = (-r * COS[k] - slope * SIN[k]) / len
            for (b in 0 until 4) {
                val d = when (b) { 0 -> w / 2 + 0.6f; 1 -> w / 2 - 0.6f; 2 -> -w / 2 + 0.6f; else -> -w / 2 - 0.6f }
                val v = i * 4 + b
                points[v * 2] = 225 + r * SIN[k] + nx * d; points[v * 2 + 1] = 225 - r * COS[k] + ny * d
                colours[v] = if (b == 0 || b == 3) clear else colour
            }
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, points.size, points, 0, null, 0, colours, 0, order, 0, order.size, mesh)
    }

    private fun smooth(v: Float) = v.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    private fun bell(v: Float, at: Float, w: Float) = if (abs(v - at) > 4 * w) 0f else exp(-((v - at) / w) * ((v - at) / w))

    companion object {
        const val STILL_S = 4f          // seconds after which nothing moves
        private const val STEPS = 144
        private const val STEP = (2 * PI / STEPS).toFloat()
        private val SIN = FloatArray(STEPS) { sin(it * 2 * PI / STEPS).toFloat() }
        private val COS = FloatArray(STEPS) { cos(it * 2 * PI / STEPS).toFloat() }
    }
}
