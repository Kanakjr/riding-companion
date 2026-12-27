package bike.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import bike.shared.Plane
import bike.shared.Spot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/** Our own offline map on the phone, north up. Moves under a finger when [free]; [pin] marks the middle. */
class StreetView(c: Context, private val free: Boolean = false, private val pin: Boolean = free) : View(c) {
    var centre: Spot? = null
    var across = 1_500f                       // metres from side to side
    var line: List<Spot> = emptyList()
    var pieces: List<Pair<Int, List<Spot>>> = emptyList()      // coloured stretches over the line
    var dots: List<Spot> = emptyList()
    var plain = false                         // the line only fills gaps between the stretches
    var me: Spot? = null
    var target: Spot? = null
    var fresh = 0; private set                 // how many streets were found
    private var origin: Spot? = null; private var radius = 0f; private var loading = false
    private val strokes = LinkedHashMap<Int, Path>(); private var strokesOf: Any? = null; private var strokesAt: Spot? = null    // one path a colour
    private val small = Path(); private val big = Path(); private val red = Path(); private var redOf: List<Spot>? = null; private var redAt: Spot? = null
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = c.resources.displayMetrics.density

    init { setBackgroundColor(BACK) }

    /** Shows the whole line with a little room round it. */
    fun fit(spots: List<Spot>) {
        if (spots.isEmpty()) return
        val s = spots.minOf { it.lat }; val n = spots.maxOf { it.lat }; val w = spots.minOf { it.lon }; val e = spots.maxOf { it.lon }
        centre = Spot((s + n) / 2, (w + e) / 2)
        val wide = (e - w) * 111_320 * cos(s * PI / 180); val tall = (n - s) * 111_320
        across = max(400.0, max(wide, if (height > 0) tall * width / height else tall) * 1.35).toFloat()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { (line.ifEmpty { area }).let { if (it.isNotEmpty()) fit(it) } }
    var area: List<Spot> = emptyList()        // what to show when there is no line

    private fun load() {
        val at = centre ?: return
        if (loading || width == 0) return
        val need = across / width * hypot(width / 2f, height / 2f)
        val o = origin
        val gone = if (o == null) Float.MAX_VALUE else Plane(o).let { hypot(it.x(at), it.y(at)) }
        if (o != null && gone + need <= radius && radius < need * 5) return
        loading = true
        val r = need * 1.6f
        Maps.streets(at, r, 12_000) { lines ->
            loading = false; origin = at; radius = r; fresh = lines.size
            small.rewind(); big.rewind()
            for (l in lines) (if (l.big) big else small).apply { moveTo(l.pts[0], l.pts[1]); for (i in 2 until l.pts.size step 2) lineTo(l.pts[i], l.pts[i + 1]) }
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val at = centre ?: return
        load()
        val k = width / across
        val o = origin ?: at
        val plane = Plane(o)
        c.save()
        c.translate(width / 2f, height / 2f); c.scale(k, k); c.translate(-plane.x(at), -plane.y(at))
        val thin = (1_500 / across).coerceIn(0.35f, 1f)
        pen.color = SMALL_ROAD; pen.strokeWidth = 3 * d * thin / k; c.drawPath(small, pen)
        pen.color = MAIN_ROAD; pen.strokeWidth = 5 * d * thin / k; c.drawPath(big, pen)
        if (redOf !== line || redAt != o) {
            red.rewind(); line.forEachIndexed { i, s -> if (i == 0) red.moveTo(plane.x(s), plane.y(s)) else red.lineTo(plane.x(s), plane.y(s)) }
            redOf = line; redAt = o
        }
        if (line.isNotEmpty()) { pen.color = if (plain) DIM else RED; pen.strokeWidth = 7 * d / k; c.drawPath(red, pen) }
        if (strokesOf !== pieces || strokesAt != o) {
            strokes.clear(); strokesOf = pieces; strokesAt = o
            for ((colour, spots) in pieces) strokes.getOrPut(colour) { Path() }.let { p -> spots.forEachIndexed { i, s -> if (i == 0) p.moveTo(plane.x(s), plane.y(s)) else p.lineTo(plane.x(s), plane.y(s)) } }
        }
        for ((colour, p) in strokes) { pen.color = colour; pen.strokeWidth = (if (pin == free) 7 else 5) * d / k; c.drawPath(p, pen) }
        for (s in dots) { dot.color = Color.BLACK; c.drawCircle(plane.x(s), plane.y(s), 6.5f * d / k, dot); dot.color = RED; c.drawCircle(plane.x(s), plane.y(s), 4.5f * d / k, dot) }
        fun ring(s: Spot, fill: Int, edge: Int) {
            dot.color = edge; c.drawCircle(plane.x(s), plane.y(s), 8 * d / k, dot); dot.color = fill; c.drawCircle(plane.x(s), plane.y(s), 5 * d / k, dot)
        }
        me?.let { ring(it, Color.BLACK, IVORY) }; target?.let { ring(it, RED, IVORY) }
        c.restore()
        if (pin) { dot.color = IVORY; c.drawCircle(width / 2f, height / 2f, 9 * d, dot); dot.color = RED; c.drawCircle(width / 2f, height / 2f, 6 * d, dot) }
    }

    private val drag = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            val at = centre ?: return false; val m = across / width
            centre = Spot(at.lat - dy * m / 111_320, at.lon + dx * m / (111_320 * cos(at.lat * PI / 180)))
            invalidate(); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { across = max(300f, across / 2); invalidate(); return true }
    })
    private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(s: ScaleGestureDetector): Boolean { across = (across / s.scaleFactor).coerceIn(300f, 120_000f); invalidate(); return true }
    })

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!free) return super.onTouchEvent(e)
        parent?.requestDisallowInterceptTouchEvent(true)
        pinch.onTouchEvent(e); if (!pinch.isInProgress) drag.onTouchEvent(e)
        return true
    }
}
