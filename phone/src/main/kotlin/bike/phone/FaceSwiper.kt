package bike.phone

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import bike.dial.DialModel
import bike.dial.DialView
import bike.dial.Faces
import kotlin.math.abs

/**
 * The round screen on the Ride page. Swipe it, or tap for the next one, and the display changes with it.
 * [live] is what the display really shows; two still pictures stand in for it while the finger moves.
 */
@SuppressLint("ViewConstructor")
class FaceSwiper(c: Context, private val live: DialView, size: Int, private val picked: () -> Unit) : FrameLayout(c) {
    private class Still(val model: DialModel, val view: DialView)
    private fun still() = DialModel().apply { heardAt = Long.MAX_VALUE / 2 }.let { Still(it, DialView(context, it, copy = true)) }
    private val old = still(); private val new = still()
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var dragging = false; private var settling = false; private var held = false
    private var speed: VelocityTracker? = null

    init {
        for (v in listOf(live, old.view, new.view)) addView(v, LayoutParams(size, size, Gravity.CENTER))
        isClickable = true; still(false)
    }

    private fun still(on: Boolean) {
        live.visibility = if (on) INVISIBLE else VISIBLE
        for (v in listOf(old.view, new.view)) v.visibility = if (on) VISIBLE else INVISIBLE
    }

    /** Only the main screen can be changed; a turn or the way to a pump stays put. */
    private fun free() = !settling && Ride.dial.navId == null && !Ride.dial.guided

    private fun beside(step: Int) = Faces.ALL.let { all -> all[(all.indexOfFirst { it.first == Ride.face } + step).mod(all.size)].first }

    private fun drag(dx: Float) {
        val to = beside(if (dx < 0) 1 else -1)
        if (new.model.face != to || old.model.face != Ride.face) { new.model.face = to; old.model.face = Ride.face; new.view.update(); old.view.update() }
        old.view.translationX = dx; new.view.translationX = dx + if (dx < 0) width else -width
    }

    private fun settle(from: Float, change: Boolean) {
        settling = true; dragging = false
        val end = if (!change) 0f else if (from < 0) -width.toFloat() else width.toFloat()
        // The display changes now, not after the slide.
        if (change) { Ride.face = new.model.face; picked() }
        val ms = (260 * abs(end - from) / width).toLong().coerceIn(90, 260)
        val away = new.view.translationX - old.view.translationX
        old.view.animate().translationX(end).setDuration(ms).setInterpolator(DecelerateInterpolator())
        new.view.animate().translationX(end + away).setDuration(ms).setInterpolator(DecelerateInterpolator()).withEndAction { still(false); settling = false }
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (free() && width > 0) { drag(-1f); still(true); settle(-1f, true) }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = false; held = free(); speed?.recycle(); speed = VelocityTracker.obtain() }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                if (!dragging && held && abs(dx) > slop && abs(dx) > abs(e.y - downY)) { dragging = true; parent.requestDisallowInterceptTouchEvent(true); still(true) }
                if (dragging) drag(dx)
            }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX
                speed?.addMovement(e); speed?.computeCurrentVelocity(1_000)
                val v = speed?.xVelocity ?: 0f
                if (dragging) settle(dx, abs(dx) > width / 4f || abs(v) > 900 && v * dx > 0)
                else if (held && abs(dx) <= slop && abs(e.y - downY) <= slop) performClick()
            }
            MotionEvent.ACTION_CANCEL -> if (dragging) settle(e.x - downX, false)
        }
        speed?.addMovement(e)
        return true
    }

    override fun onDetachedFromWindow() { speed?.recycle(); speed = null; super.onDetachedFromWindow() }
}
