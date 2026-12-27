package bike.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import bike.dial.svgPath

const val BACK = 0xFF0B0A09.toInt(); const val PANEL = 0xFF1D1B18.toInt(); const val PANEL2 = 0xFF2B2823.toInt()
const val IVORY = 0xFFF4EDDF.toInt(); const val DIM = 0xFFA79F90.toInt(); const val RED = 0xFFFF5A3C.toInt()
const val ONRED = 0xFF1A0803.toInt(); const val AMBER = 0xFFFFC23D.toInt(); const val GREEN = 0xFF6EDB8F.toInt(); const val LINE = 0xFF3A362F.toInt()
const val SMALL_ROAD = 0xFF6A6356.toInt(); const val MAIN_ROAD = 0xFFA1988A.toInt()

object Icons {
    const val CHECK = "M5 12.5L10 17.5L19 7"; const val CROSS = "M6 6L18 18M18 6L6 18"; const val GET = "M12 4V15M8 11L12 15L16 11M5 20H19"
    const val BACK = "M15 5L8 12L15 19"; const val NEXT = "M9 5L16 12L9 19"; const val SEARCH = "M11 4A7 7 0 1 0 11 18A7 7 0 1 0 11 4M16.5 16.5L21 21"
    const val SHARE = "M12 15V4M8 8L12 4L16 8M5 13V20H19V13"; const val HOME = "M4 11L12 4L20 11V20H14V14H10V20H4Z"; const val WORK = "M4 8H20V19H4ZM9 8V5H15V8"
    const val PIN = "M12 21C10 17 5 14 5 9.5A7 7 0 0 1 19 9.5C19 14 14 17 12 21ZM12 9.5V9.6"; const val CLOCK = "M12 3A9 9 0 1 0 12 21A9 9 0 1 0 12 3M12 7V12L15 14"
    const val RIDE = "M12 3A9 9 0 1 0 12 21A9 9 0 1 0 12 3M12 12L16 8"; const val MAP = "M4 6L9 4L15 6L20 4V18L15 20L9 18L4 20ZM9 4V18M15 6V20"
    const val BARS = "M5 19V11M12 19V5M19 19V14"; const val WATCH = "M12 3A7 7 0 1 0 12 17A7 7 0 1 0 12 3M12 17V21M7 21H17"
    const val WARN = "M12 4L21 20H3ZM12 10V14M12 17V17.1"; const val FUEL = "M5 20V5H13V20M3 20H15M13 10H16V16A2 2 0 0 0 20 16V9L17 6M7 9H11"
    const val FOOD = "M7 4V20M4 4V9A3 3 0 0 0 10 9V4M17 20V4C14 5 14 12 17 13"
}

class IconView(c: Context, d: String, private val colour: Int) : View(c) {
    private val path: Path = svgPath(d)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(c: Canvas) { c.scale(width / 24f, height / 24f); p.color = colour; c.drawPath(path, p) }
}

/** The approved look as a few building blocks. Sizes are in dp and sp. */
class Ui(val c: Context) {
    val bold: Typeface = Typeface.createFromAsset(c.assets, "saira_bold.ttf")
    val semi: Typeface = Typeface.createFromAsset(c.assets, "saira_semibold.ttf")
    fun dp(v: Number) = (v.toFloat() * c.resources.displayMetrics.density + 0.5f).toInt()

    fun text(s: CharSequence, size: Number, colour: Int = IVORY, face: Typeface = semi) = TextView(c).apply {
        text = s; textSize = size.toFloat(); setTextColor(colour); typeface = face; includeFontPadding = false; fontFeatureSettings = "tnum"
    }

    fun box(colour: Int, r: Number = 16, press: Boolean = true): android.graphics.drawable.Drawable {
        val d = GradientDrawable().apply { setColor(colour); cornerRadius = dp(r).toFloat() }
        return if (press) RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), d, d) else d
    }

    fun col(gap: Number = 0, vararg v: View) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; v.forEach { add(it, gap) } }
    fun LinearLayout.add(v: View, gap: Number = 0, w: Int = -1, h: Int = -2, weight: Float = 0f) {
        val p = LinearLayout.LayoutParams(w, h, weight)
        if (childCount > 0) if (orientation == LinearLayout.VERTICAL) p.topMargin = dp(gap) else p.marginStart = dp(gap)
        addView(v, p)
    }
    fun row(gap: Number = 0) = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; tag = gap }

    fun button(s: String, icon: String? = null, back: Int = RED, front: Int = if (back == RED) ONRED else IVORY, height: Number = 62, size: Number = 21, tap: () -> Unit) = row().apply {
        gravity = Gravity.CENTER; background = box(back, if (height.toInt() > 50) 16 else 12); isClickable = true; contentDescription = s
        minimumHeight = dp(height); setPadding(dp(16), 0, dp(16), 0)
        icon?.let { addView(IconView(c, it, front), dp(24), dp(24)) }
        addView(text(s, size, front, bold).apply { if (icon != null) setPadding(dp(10), 0, 0, 0) })
        setOnClickListener { tap() }
    }

    /** A line in a list: icon, words, and something at the end. */
    fun item(icon: String, title: String, note: String?, end: View? = null, tint: Int = RED, tap: (() -> Unit)? = null): View {
        val words = col(3, text(title, 19)).apply { if (note != null) addView(text(note, 16, DIM).apply { setPadding(0, dp(3), 0, 0) }) }
        val r = row().apply {
            minimumHeight = dp(64); setPadding(0, dp(8), 0, dp(8))
            addView(IconView(c, icon, tint), dp(24), dp(24))
            addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14); marginEnd = dp(10) })
            end?.let { addView(it) }
            if (tap != null) { isClickable = true; background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, GradientDrawable().apply { setColor(-1) }); setOnClickListener { tap() } }
        }
        return LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(rule()); addView(r) }
    }

    fun rule() = View(c).apply { setBackgroundColor(LINE); layoutParams = LinearLayout.LayoutParams(-1, maxOf(1, dp(1))) }
    fun list(vararg v: View) = col(0, *v).apply { addView(rule()) }

    fun toggle(name: String, on: Boolean, change: (Boolean) -> Unit): View = object : View(c) {
        var v = on
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            isClickable = true; contentDescription = "$name, ${if (on) "on" else "off"}"
            setOnClickListener { v = !v; contentDescription = "$name, ${if (v) "on" else "off"}"; invalidate(); change(v) }
        }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(60), dp(48))
        override fun onDraw(c: Canvas) {
            val h = dp(34).toFloat(); val top = (height - h) / 2
            p.color = if (v) RED else 0xFF4A443B.toInt(); c.drawRoundRect(0f, top, width.toFloat(), top + h, h / 2, h / 2, p)
            p.color = IVORY; c.drawCircle(if (v) width - h / 2 else h / 2, height / 2f, h / 2 - dp(4), p)
        }
    }

    fun figure(value: String, name: String): Pair<View, TextView> {
        val n = text(value, 30).apply { gravity = Gravity.CENTER }
        return col(4, n, text(name, 16, DIM).apply { gravity = Gravity.CENTER }) to n
    }

    fun header(title: String, back: (() -> Unit)? = null, end: View? = null) = row().apply {
        minimumHeight = dp(48)
        if (back != null) addView(IconView(c, Icons.BACK, IVORY).apply {
            setPadding(0, 0, 0, 0); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES; contentDescription = "Back"; isClickable = true; setOnClickListener { back() }
        }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) })
        addView(text(title, 32).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        end?.let { addView(it) }
    }

    /** Text with a coloured dot; call the result to change it. */
    fun status(): Pair<View, (String, Int) -> Unit> {
        val dot = View(c); val t = text("", 17)
        val r = row().apply { addView(dot, dp(10), dp(10)); addView(t.apply { setPadding(dp(8), 0, 0, 0) }) }
        return r to { s, colour -> if (t.text != s) t.text = s; dot.background = box(colour, 5, false) }
    }

    fun centred(v: View, size: Number) = FrameLayout(c).apply { addView(v, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER)) }
    fun space() = View(c).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
}

fun ViewGroup.clear() = removeAllViews()
