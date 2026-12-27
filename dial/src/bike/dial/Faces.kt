package bike.dial

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Calendar

/** Still main screens, the ones picked from design/faces.py. Drawn once into a picture, faded in, then left alone. */
class Faces(private val bold: Typeface, private val semi: Typeface) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val show = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val place = Matrix()
    private var shader: BitmapShader? = null
    private var made: String? = null

    /** [t] is seconds since the bike came on; [note] is a warning that takes the place of the small words. */
    fun draw(c: Canvas, face: String, t: Float, note: String?, scale: Float) {
        val key = "$face|$note|$scale"
        val s = shader?.takeIf { key == made } ?: make(face, note, scale).also { shader = it; made = key; show.shader = it }
        // A little larger than the glass and moved every minute, so bright letters do not wear into the screen.
        val m = Calendar.getInstance().get(Calendar.MINUTE)
        place.setScale(1 / scale, 1 / scale)
        place.postScale(GROW, GROW, 225f, 225f)
        val by = if (face == GAUGE) 1f else 3f          // its ring follows the edge, so a larger move would show
        place.postTranslate((m % 3 - 1) * by, (m / 3 % 3 - 1) * by)
        s.setLocalMatrix(place)
        show.alpha = (255 * (t / FADE_S).coerceIn(0f, 1f)).toInt()
        c.drawCircle(225f, 225f, 225f, show)
    }

    private fun make(face: String, note: String?, scale: Float): BitmapShader {
        val n = (450 * scale).toInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.scale(scale, scale)
        when (face) {
            NUMBER -> {
                back(c, 0xFF3B4044, 0xFF131517)
                if (note == null) word(c, "XSR", 124f, 74f, CREAM, bold, 0.054f) else word(c, note, 118f, 46f, DialView.AMBER, semi)
                ink.color = PLATE; c.drawOval(75f, 162f, 375f, 362f, ink)
                edge(3f, DARK) { c.drawOval(85f, 172f, 365f, 352f, ink) }
                word(c, "155", 311f, 138f, DARK, bold)
            }
            GAUGE -> {
                back(c, 0xFF17191B)
                edge(7f, 0xFFC9CDD0.toInt()) { c.drawCircle(225f, 225f, 212f, ink) }
                for (a in -120..120 step 10) {
                    val big = a % 30 == 0; val last = a == 120
                    c.save(); c.rotate(a.toFloat(), 225f, 225f)
                    edge(if (last) 9f else if (big) 7f else 3f, if (last) HOT else CREAM) { c.drawLine(225f, 26f, 225f, if (last) 63f else if (big) 55f else 43f, ink) }
                    c.restore()
                }
                word(c, "XSR", 240f, 112f, CREAM, bold)
                small(c, note, 304f, 50f, HOT, gap = 0.06f)
            }
            SLANT -> {
                back(c, 0xFF2A1A12)
                c.save(); c.rotate(-32f, 225f, 225f)
                for ((k, y) in listOf(0xFFA8371F to 292f, 0xFFD9772B to 322f, 0xFFE3B04B to 352f)) { ink.color = k.toInt(); c.drawRect(-100f, y, 550f, y + 24, ink) }
                c.restore()
                word(c, "XSR", 212f, 140f, CREAM, bold, x = 212f)
                if (note == null) word(c, "155", 266f, 48f, 0xFFE3B04B.toInt(), semi, x = 146f) else word(c, note, 262f, 38f, DialView.AMBER, semi, x = 150f)
            }
            SUNSET -> {
                val sky = 0xFF111B2B.toInt()
                back(c, 0xFF111B2B)
                ink.shader = LinearGradient(0f, 78f, 0f, 314f, 0xFFF2B84B.toInt(), 0xFFC8362B.toInt(), Shader.TileMode.CLAMP)
                ink.color = -1; c.drawCircle(225f, 196f, 118f, ink); ink.shader = null
                ink.color = sky
                for ((y, h) in listOf(212f to 5f, 232f to 8f, 254f to 12f, 279f to 40f)) c.drawRect(90f, y, 360f, y + h, ink)
                if (note == null) word(c, "XSR 155", 352f, 72f, CREAM, bold, 0.014f) else word(c, note, 346f, 52f, DialView.AMBER, semi)
            }
            GREEN -> { back(c, 0xFF12382C); word(c, "XSR", 246f, 150f, 0xFFF4EDDF.toInt(), bold); small(c, note, 316f, 56f, 0xFFE0B45C.toInt()) }
            // Amber cannot be read on cream, so the warning is dark red there.
            PAPER -> { back(c, 0xFFEFE6D3); word(c, "XSR", 246f, 150f, DARK, bold); small(c, note, 318f, 62f, 0xFFD8432A.toInt(), bold, warn = 0xFFA81F12.toInt()) }
            DUSK -> { back(c, 0xFFF07A3A, 0xFFB53A4A, 0xFF2B1236); word(c, "XSR", 250f, 146f, 0xFFFFF6E8.toInt(), bold); small(c, note, 316f, 54f, 0xFFFFD2A8.toInt(), warn = 0xFFFFE08A.toInt()) }
            else -> {
                back(c, 0xFF3B4044, 0xFF131517)
                word(c, "XSR", 218f, 146f, CREAM, bold)
                for ((k, y) in listOf(0xFFC8402C to 246f, 0xFFE08A3A to 265f, 0xFFE9C46A to 284f)) { ink.color = k.toInt(); c.drawRect(0f, y, 450f, y + 13, ink) }
                small(c, note, 370f, 60f, CREAM)
            }
        }
        // A picture that can no longer change is sent to the graphics chip only once.
        return BitmapShader(b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() }, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    /** One colour, or an even blend from top to bottom. */
    private fun back(c: Canvas, vararg k: Long) {
        val all = IntArray(k.size) { k[it].toInt() }
        ink.color = all[0]
        if (all.size > 1) ink.shader = LinearGradient(0f, 0f, 0f, 450f, all, null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 450f, 450f, ink); ink.shader = null
    }

    private inline fun edge(w: Float, colour: Int, body: () -> Unit) {
        ink.style = Paint.Style.STROKE; ink.strokeWidth = w; ink.color = colour; body(); ink.style = Paint.Style.FILL
    }

    private fun small(c: Canvas, note: String?, y: Float, size: Float, colour: Int, face: Typeface = semi, gap: Float = 0f, warn: Int = DialView.AMBER) =
        if (note == null) word(c, "155", y, size, colour, face, gap) else word(c, note, y - 4, 44f, warn, semi)

    private fun word(c: Canvas, s: String, y: Float, size: Float, colour: Int, face: Typeface, gap: Float = 0f, x: Float = 225f) {
        ink.typeface = face; ink.textSize = size; ink.color = colour; ink.letterSpacing = gap
        c.drawText(s, x, y, ink)
    }

    companion object {
        const val STRIPES = "stripes"; const val NUMBER = "number"; const val GAUGE = "gauge"; const val SLANT = "slant"; const val SUNSET = "sunset"
        const val GREEN = "green"; const val PAPER = "cream"; const val DUSK = "dusk"; const val RINGS = "rings"
        /** In the order the phone shows them. */
        val ALL = listOf(STRIPES to "Tank stripes", NUMBER to "Race number", GAUGE to "Old gauge", SLANT to "Slant stripes", SUNSET to "Sunset",
            GREEN to "Racing green", PAPER to "Cream", DUSK to "Dusk", RINGS to "Rings")
        fun name(face: String) = ALL.firstOrNull { it.first == face }?.second ?: ALL[0].second
        const val FADE_S = 0.6f
        /** Where the "Bump" label goes: over the small words, never across the big ones. */
        fun bumpY(face: String) = when (face) { NUMBER -> 116f; RINGS -> 352f; GAUGE -> 306f; SLANT -> 93f; SUNSET -> 160f; GREEN, PAPER, DUSK -> 316f; else -> 367f }
        private const val GROW = 1.02f
        private const val CREAM = 0xFFF0E4CB.toInt(); private const val PLATE = 0xFFEDE2CA.toInt(); private const val DARK = 0xFF14110E.toInt(); private const val HOT = 0xFFE5432D.toInt()
    }
}
