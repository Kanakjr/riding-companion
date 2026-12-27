package bike.dial

import android.graphics.Path
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Reads the few absolute path commands our icons use: M L H V C Q A (circles only) Z. */
fun svgPath(d: String): Path {
    val out = Path()
    val t = Regex("[A-Za-z]|-?\\d+(?:\\.\\d+)?").findAll(d).map { it.value }.toList()
    var i = 0; var cmd = 'M'; var x = 0f; var y = 0f
    fun n() = t[i++].toFloat()
    while (i < t.size) {
        if (t[i][0].isLetter()) cmd = t[i++][0]
        when (cmd) {
            'M' -> { x = n(); y = n(); out.moveTo(x, y); cmd = 'L' }
            'L' -> { x = n(); y = n(); out.lineTo(x, y) }
            'H' -> { x = n(); out.lineTo(x, y) }
            'V' -> { y = n(); out.lineTo(x, y) }
            'Q' -> { val a = n(); val b = n(); x = n(); y = n(); out.quadTo(a, b, x, y) }
            'C' -> { val a = n(); val b = n(); val e = n(); val f = n(); x = n(); y = n(); out.cubicTo(a, b, e, f, x, y) }
            'A' -> {
                var r = n(); n(); n(); val large = n() != 0f; val clockwise = n() != 0f; val ex = n(); val ey = n()
                val dx = ex - x; val dy = ey - y; val half = hypot(dx, dy) / 2
                r = maxOf(r, half)
                val h = sqrt(r * r - half * half) * if (large == clockwise) -1 else 1
                val cx = (x + ex) / 2 - dy / (2 * half) * h; val cy = (y + ey) / 2 + dx / (2 * half) * h
                val from = Math.toDegrees(atan2(y - cy, x - cx).toDouble()).toFloat()
                var turn = Math.toDegrees(atan2(ey - cy, ex - cx).toDouble()).toFloat() - from
                if (clockwise && turn <= 0) turn += 360f
                if (!clockwise && turn >= 0) turn -= 360f
                out.arcTo(cx - r, cy - r, cx + r, cy + r, from, turn, false)
                x = ex; y = ey
            }
            'Z' -> out.close()
            else -> error("path command $cmd")
        }
    }
    return out
}
