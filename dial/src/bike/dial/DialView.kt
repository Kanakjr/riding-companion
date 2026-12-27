package bike.dial

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import bike.shared.MapPack
import bike.shared.Nav
import java.nio.ByteBuffer
import java.util.Calendar
import kotlin.math.abs

/**
 * The whole watch screen. Drawn on a 450 x 450 grid (see design/) and scaled to the real screen.
 * The phone shows a [copy] of it.
 * Red is the road ahead; yellow is only ever "something is wrong".
 */
class DialView(context: Context, private val model: DialModel, private val copy: Boolean = false) : View(context) {
    enum class Scene { WAKE, IDLE, TURN, FREE, ARRIVED, NO_PHONE, NO_CHARGER, HOT, RESTING, CARD, SAID, WAY }

    private val bold = face("saira_bold.ttf")
    private val semi = face("saira_semibold.ttf")
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val picturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paths = HashMap<String, Path>()
    private val badge = Badge(bold, semi)
    private val faces = Faces(bold, semi)
    private var bornAt = SystemClock.elapsedRealtime()
    private var powered = true
    private var hotAt = 0L
    private var metres = -1f          // what is drawn; follows the real distance smoothly
    private var target = -1f
    private var turnKey: String? = null
    private var glide: ValueAnimator? = null
    private var picture: Bitmap? = null
    private var pictureOf: ByteArray? = null
    var scene = Scene.WAKE; private set

    init { if (!copy) setBackgroundColor(Color.BLACK) }

    private val missing = if (copy) "No display" else "No phone"

    private fun face(file: String): Typeface = try { Typeface.createFromAsset(context.assets, file) }
        catch (e: RuntimeException) { Typeface.create("sans-serif-condensed", Typeface.BOLD) }

    private fun now() = SystemClock.elapsedRealtime()

    private fun pick(): Scene {
        if (model.hot) {
            if (hotAt == 0L) hotAt = now()
            return if (now() - hotAt < 10_000) Scene.HOT else Scene.RESTING
        }
        hotAt = 0
        // The bike came on again while the app stayed open: play the start again. A blink of the plug does not count.
        if (model.plugged && !powered && now() - model.unpluggedAt > 5_000 && now() - bornAt > 5_000) bornAt = now()
        powered = model.plugged
        val nav = model.navId != null
        if (!nav && !copy && now() - bornAt < WAKE_MS) return Scene.WAKE       // never in front of a turn
        // An old turn must never look live.
        if (nav && now() - model.heardAt > STALE_MS) return Scene.NO_PHONE
        if (nav && !model.plugged && now() - model.unpluggedAt < 5_000) return Scene.NO_CHARGER
        // Nothing may cover a turn that is close.
        if (!nav || target !in 0f..150f) { if (model.saying) return Scene.SAID; if (model.peeking) return Scene.CARD }
        if (!nav && model.guided) return Scene.WAY
        if (!nav) return if (model.flipped && model.mapReady && now() - model.heardAt < STALE_MS) Scene.FREE else Scene.IDLE
        return if (model.arrow == "arrive" && target in 0f..15f) Scene.ARRIVED else Scene.TURN
    }

    /** Call whenever State changed. */
    fun update() {
        val m = Nav.metres(model.distance)?.toFloat() ?: -1f
        val key = "${model.arrow}|${model.road}|${model.iconKey}"
        if (m != target || key != turnKey) {
            glide?.cancel()
            // Count down smoothly, but jump straight to a new turn's distance.
            if (key == turnKey && metres > 0 && m >= 0 && m < metres && metres - m < 200) {
                glide = ValueAnimator.ofFloat(metres, m).apply {
                    duration = 700; interpolator = DecelerateInterpolator()
                    addUpdateListener { metres = it.animatedValue as Float; invalidate() }
                    start()
                }
            } else metres = m
            target = m; turnKey = key
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val began = now()
        scene = pick()
        if (scene == Scene.RESTING) { again(1_000); return }
        c.save()
        c.scale(width / 450f, height / 450f)
        when (scene) {
            Scene.WAKE, Scene.IDLE -> { idle(c); if (scene == Scene.IDLE) bump(c, Faces.bumpY(model.face)) }
            Scene.TURN -> {
                sweep(c, if (metres < 0) 0f else metres / 10f)
                val wantArrow = !model.mapReady || (when (model.view) {
                    "map" -> false; "arrow" -> true; else -> metres in 0f..model.arrowAt.toFloat()
                } != model.flipped)
                blend(if (wantArrow) 1f else 0f)
                // One fades out before the other comes in, so two numbers never overlap.
                if (mix < 0.5f) faded(c, 1 - 2 * mix) { map(c); mapFoot(c); bump(c, 116f) }
                if (mix > 0.5f) faded(c, 2 * mix - 1) { turn(c) }
            }
            Scene.FREE -> { ring(c) { UNLIT }; map(c); bump(c, 116f); text(c, time(), 376f, 76f, IVORY, bold) }
            Scene.ARRIVED -> { ring(c) { RED }; glyph(c, PIN, 225f, 146f, 1.15f, 19f, RED); text(c, "Arrived", 306f, 86f, IVORY, bold); text(c, model.road.orEmpty().let(Nav::shortRoad), 366f, 46f, IVORY, semi) }
            Scene.NO_PHONE -> alert(c, PHONE, missing, "Reconnecting")
            Scene.NO_CHARGER -> alert(c, BATTERY, "No charger", "${model.level}% left")
            Scene.HOT -> alert(c, HEAT, "Too hot", "Screen resting")
            Scene.CARD -> if (model.atHome) model.cards.getOrNull(model.card)?.let { homeCard(c, it, true) } else card(c)
            Scene.WAY -> if (wayMap()) { ring(c) { UNLIT }; map(c); bump(c, 116f); wayFoot(c, model.way!!) } else homeCard(c, model.way!!, false)
            Scene.SAID -> { val k = if (model.saidWell) GREEN else AMBER; ring(c) { k }; glyph(c, if (model.saidWell) TICK else CROSS, 225f, 140f, 1f, 17f, k); text(c, model.said.orEmpty(), 286f, 76f, IVORY, bold); text(c, model.saidMore, 344f, 42f, IVORY, semi) }
            Scene.RESTING -> {}
        }
        c.restore()
        frameAt = now()
        val moving = scene == Scene.TURN && (mix < 0.5f || mix != blendTo) || scene == Scene.FREE || scene == Scene.WAY && wayMap() || (scene == Scene.IDLE || scene == Scene.WAKE) && sinceOn() < (if (model.face == Faces.RINGS) Badge.STILL_S else Faces.FADE_S) + 0.2f
        if (!moving && model.bumpNear && now() - model.bumpSince < 300) again(16)
        else if (moving) {
            // A map that stands still, at a red light, needs no smooth motion.
            val still = (scene == Scene.TURN && mix == 0f && blendTo == 0f || scene == Scene.FREE || scene == Scene.WAY) && now() - shiftAt > 2_000
            val gap = if (still) STILL_MS else FRAME_MS
            again((gap - (now() - began)).coerceAtLeast(1))
        }
        else again(1_000 - System.currentTimeMillis() % 1_000)
    }

    // One next frame at a time. Every message from the phone also redraws, and each of those used to start a loop of its own.
    private val next = Runnable { invalidate() }
    private fun again(ms: Long) { removeCallbacks(next); postDelayed(next, ms) }

    /** Seconds since the bike came on. The phone's copy skips the start. */
    private fun sinceOn() = if (copy) 60f else (now() - bornAt) / 1_000f

    private fun idle(c: Canvas) {
        val note = if (now() - model.heardAt < STALE_MS || sinceOn() < 12) null else missing
        if (model.face == Faces.RINGS) badge.draw(c, sinceOn(), note, width / 450f)
        else faces.draw(c, model.face, sinceOn(), note, width / 450f)
    }

    // ---- the map

    private var mix = 1f
    private var blendTo = 1f
    private var frameAt = 0L
    private var zoom = 0.6f
    private var drawn: MapPack? = null
    private val small = Path(); private val big = Path(); private val route = Path(); private val ahead = Path()
    private val measure = PathMeasure()
    private var poseSeen = 0L
    private var shiftAt = 0L
    private val from = FloatArray(4); private val at = FloatArray(4)    // x, y, heading, done
    private val disc = Path().apply { addCircle(225f, 225f, 186f, Path.Direction.CW) }
    private val me = svgPath("M225 220L250 276L225 262L200 276Z")

    private fun blend(to: Float) {
        val dt = (now() - frameAt).coerceIn(0, 100) / 400f
        blendTo = to
        mix = if (abs(to - mix) <= dt) to else mix + dt * if (to > mix) 1 else -1
    }

    private inline fun faded(c: Canvas, alpha: Float, body: () -> Unit) {
        val n = if (alpha < 1f) c.saveLayerAlpha(0f, 0f, 450f, 450f, (255 * alpha).toInt()) else c.save()
        body(); c.restoreToCount(n)
    }

    private fun load(p: MapPack) {
        fun Path.add(pts: FloatArray) { if (pts.size >= 4) { moveTo(pts[0], pts[1]); for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1]) } }
        small.rewind(); big.rewind(); route.rewind()
        for (l in p.lines) (if (l.big) big else small).add(l.pts)
        route.add(p.route); measure.setPath(route, false)
        drawn = p; poseSeen = 0
    }

    /** The phone sends a position each second; glide between them. */
    private fun follow() {
        val m = model
        if (m.poseAt != poseSeen) {
            val fresh = poseSeen == 0L
            poseSeen = m.poseAt
            if (fresh) { at[0] = m.x; at[1] = m.y; at[2] = m.heading; at[3] = m.done }
            at.copyInto(from)
        }
        val t = ((now() - m.poseAt) / 1_000f).coerceIn(0f, 1f)
        at[0] = from[0] + (m.x - from[0]) * t; at[1] = from[1] + (m.y - from[1]) * t
        at[2] = from[2] + (((m.heading - from[2]) % 360 + 540) % 360 - 180) * t
        at[3] = from[3] + (m.done - from[3]) * t
        val far = if (metres < 0) 0.6f else (190f / (metres + 40)).coerceIn(0.36f, 1.3f)
        if (abs(m.x - from[0]) + abs(m.y - from[1]) > 0.5f || abs(((m.heading - from[2]) % 360 + 540) % 360 - 180) > 1 || abs(far - zoom) > 0.01f) shiftAt = now()
        zoom += (far - zoom) * ((now() - frameAt).coerceIn(0, 100) / 700f)
        frameAt = now()
    }

    private fun map(c: Canvas) {
        val p = model.pack ?: return
        if (p !== drawn) load(p)
        follow()
        c.save(); c.clipPath(disc); c.clipRect(0f, 0f, 450f, 306f)
        c.translate(225f, 250f); c.rotate(-at[2]); c.scale(zoom, zoom); c.translate(-at[0], -at[1])
        line.color = ROAD; line.strokeWidth = 6 / zoom; c.drawPath(small, line)
        line.color = MAIN; line.strokeWidth = 10 / zoom; c.drawPath(big, line)
        if (model.line && (scene == Scene.TURN || scene == Scene.WAY)) {
            ahead.rewind(); measure.getSegment(at[3], measure.length, ahead, true)
            line.color = RED; line.strokeWidth = 17 / zoom; c.drawPath(ahead, line)
        }
        c.restore()
        line.color = Color.BLACK; line.strokeWidth = 8f; c.drawPath(me, line)
        fill.color = IVORY; c.drawPath(me, fill)
    }

    private fun mapFoot(c: Canvas) {
        if (model.distance == null) {
            // The marker already says "straight on", so the name gets the whole width.
            text(c, fit(Nav.shortRoad(model.road.orEmpty()), 40f, 244f), 360f, 40f, IVORY, semi)
            return
        }
        val (n, unit) = Nav.show(metres.toInt().takeIf { metres >= 0 }, model.distance)
        fill.typeface = bold; fill.textSize = 76f; val a = fill.measureText(n)
        fill.typeface = semi; fill.textSize = 42f; val b = if (unit.isEmpty()) 0f else fill.measureText(unit) + 6
        val left = 225 - (68 + a + b) / 2
        val own = ARROWS[model.arrow]
        if (own != null) glyph(c, own, left + 28, 350f, 0.38f, 26f, RED)
        else googlePicture()?.let { c.save(); c.translate(left, 322f); c.scale(56f / 48, 56f / 48); c.drawBitmap(it, 0f, 0f, picturePaint); c.restore() }
        fill.color = IVORY; fill.textAlign = Paint.Align.LEFT
        fill.typeface = bold; fill.textSize = 76f; c.drawText(n, left + 68, 376f, fill)
        fill.typeface = semi; fill.textSize = 42f; c.drawText(unit, left + 68 + a + 6, 376f, fill)
        fill.textAlign = Paint.Align.CENTER
    }

    private fun time() = Calendar.getInstance().let { "%d:%02d".format((it.get(Calendar.HOUR) + 11) % 12 + 1, it.get(Calendar.MINUTE)) }

    private fun turn(c: Canvas) {
        val near = if (metres < 0) 0f else ((100 - metres) / 100).coerceIn(0f, 1f)
        val scale = 1.06f + 0.08f * near
        // Our own arrow where the words are certain, otherwise the picture Google Maps sent.
        val own = ARROWS[model.arrow]
        val pic = if (own == null) googlePicture() else null
        when {
            own != null -> glyph(c, own, 225f, 132f, scale, 21f, IVORY)
            pic != null -> {
                val size = 150f * scale
                c.save(); c.translate(225f - size / 2, 136f - size / 2); c.scale(size / 48, size / 48)
                c.drawBitmap(pic, 0f, 0f, picturePaint); c.restore()
            }
            else -> text(c, "?", 176f, 130f, IVORY, bold)
        }
        if (model.distance == null) {      // "Head toward ..." comes without a distance
            text(c, fit(Nav.shortRoad(model.road.orEmpty()), 58f, 330f), 304f, 58f, IVORY, semi)
            return
        }
        val (n, unit) = Nav.show(metres.toInt().takeIf { metres >= 0 }, model.distance)
        fill.typeface = bold; fill.textSize = 122f
        val a = fill.measureText(n)
        fill.typeface = semi; fill.textSize = 58f
        val b = if (unit.isEmpty()) 0f else fill.measureText(unit) + 8
        val left = 225 - (a + b) / 2
        fill.color = IVORY
        fill.textAlign = Paint.Align.LEFT
        fill.typeface = bold; fill.textSize = 122f; c.drawText(n, left, 306f, fill)
        fill.typeface = semi; fill.textSize = 58f; if (unit.isNotEmpty()) c.drawText(unit, left + a + 8, 306f, fill)
        fill.textAlign = Paint.Align.CENTER
        // The road's name is the one thing that can wait.
        if (model.bumpNear) bump(c, 362f) else text(c, fit(Nav.shortRoad(model.road.orEmpty()), 46f, 276f), 356f, 46f, IVORY, semi)
    }

    /** "Bump": a hole or a speed breaker we have felt here before. Pops in, then stands still. */
    private fun bump(c: Canvas, y: Float) {
        if (!model.bumpNear) return
        val t = ((now() - model.bumpSince) / 220f).coerceIn(0f, 1f)
        c.save(); c.translate(225f, y - 18); c.scale(0.6f + 0.4f * t, 0.6f + 0.4f * t)
        fill.color = Color.BLACK; c.drawRoundRect(-116f, -29f, 116f, 29f, 29f, 29f, fill)
        line.color = AMBER; line.strokeWidth = 9f; c.drawPath(hump, line)
        fill.typeface = bold; fill.textSize = 54f; fill.color = AMBER; c.drawText("Bump", 40f, 19f, fill)
        c.restore()
    }
    private val hump = svgPath("M-100 14H-92C-82 14 -82 -14 -69 -14C-56 -14 -56 14 -46 14H-38")

    /** Whole words only: a shorter name reads better at speed than a cut one. */
    private fun fit(s: String, size: Float, room: Float): String {
        fill.typeface = semi; fill.textSize = size
        var words = s.split(' ').filter { it.isNotEmpty() }
        while (words.size > 1 && fill.measureText(words.joinToString(" ")) > room) words = words.dropLast(1)
        var one = words.joinToString(" ")
        while (one.length > 3 && fill.measureText(one) > room) one = one.dropLast(1)
        return one
    }

    private fun card(c: Canvas) {
        val k = model.cards.getOrNull(model.card)
        val top = when (k?.kind) { "go" -> PIN; "home" -> if (k.dir == null) HOUSE else null; "ride" -> LANE; "fuel" -> DROP; else -> CLOCK }
        if (top != null) glyph(c, top, 225f, 118f, 1f, 13f, RED)
        else { c.save(); c.rotate(k!!.dir!!, 225f, 122f); glyph(c, WAY, 225f, 122f, 1.25f, 19f, RED); c.restore() }
        text(c, k?.big ?: time(), 274f, if (k == null) 124f else 100f, IVORY, bold)
        text(c, k?.sub ?: java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date()), 334f, 48f, IVORY, semi)
        val n = model.cards.size + 1; val on = model.card.coerceAtMost(n - 1)
        for (i in 0 until n) { fill.color = if (i == on) RED else UNLIT; c.drawCircle(225f + (i - (n - 1) / 2f) * 26, 390f, if (i == on) 8f else 6f, fill) }
    }

    // ---- the main screen's cards. Each has its own colour, so it is known before it is read (design/cards.py).

    private class Look(val back: Int, val ink: Int, val soft: Int, val icon: String)
    private fun look(kind: String) = LOOKS[kind] ?: LOOKS.getValue("spot")

    private fun wayMap() = model.mapReady && model.line && !model.flipped

    private fun homeCard(c: Canvas, k: DialModel.Card, dots: Boolean) {
        val l = look(k.kind)
        fill.color = l.back; c.drawCircle(225f, 225f, 226f, fill)
        val place = k.kind == "pump" || k.kind == "home"
        when {
            k.kind == "music" -> for (i in BARS.indices) { val h = if (k.dir == 1f) BARS[i] else 20f; fill.color = l.soft; c.drawRoundRect(105f + i * 28, 124f - h / 2, 121f + i * 28, 124f + h / 2, 8f, 8f, fill) }
            place && k.dir != null -> {
                c.save(); c.rotate(k.dir, 225f, 122f); c.translate(225f, 122f)
                val p = paths.getOrPut(POINTER) { svgPath(POINTER) }
                fill.color = l.ink; c.drawPath(p, fill); line.color = l.ink; line.strokeWidth = 8f; c.drawPath(p, line); c.restore()
                icon(c, l.icon, 374f, 1.9f, l.soft)
            }
            else -> icon(c, l.icon, 122f, 5.4f, l.ink)
        }
        if (k.kind == "music") title(c, k.big, l.ink) else measured(c, k.big, 292f, l.ink)
        val room = 350f; fill.typeface = semi; fill.textSize = 44f
        text(c, fit(k.sub, 44f, room), 342f, 44f, l.soft, semi)
        if (dots) for (i in model.cards.indices) { fill.color = l.ink; fill.alpha = if (i == model.card) 255 else 90; c.drawCircle(225f + (i - (model.cards.size - 1) / 2f) * 24, 418f, if (i == model.card) 7f else 5f, fill); fill.alpha = 255 }
    }

    private fun icon(c: Canvas, d: String, y: Float, s: Float, colour: Int, x: Float = 225f) = glyph(c, d, x - 12 * s, y - 12 * s, s, 2f, colour)

    /** "1.2 km" with a small unit; words just as large as they fit. */
    private fun measured(c: Canvas, s: String, y: Float, colour: Int) {
        val n = s.substringBeforeLast(' '); val unit = s.substringAfterLast(' ', "")
        if (s.firstOrNull()?.isDigit() != true || unit !in setOf("m", "km")) {
            fill.typeface = bold; var size = 112f; fill.textSize = size
            while (size > 50 && fill.measureText(s) > 370) { size -= 4; fill.textSize = size }
            return text(c, fit(s, size, 390f), y, size, colour, bold)
        }
        fill.typeface = bold; fill.textSize = 118f; val a = fill.measureText(n); fill.textSize = 58f; val b = fill.measureText(unit) + 10
        fill.color = colour; fill.textAlign = Paint.Align.LEFT; val left = 225 - (a + b) / 2
        fill.textSize = 118f; c.drawText(n, left, y, fill); fill.textSize = 58f; c.drawText(unit, left + a + 10, y, fill)
        fill.textAlign = Paint.Align.CENTER
    }

    /** A song: one large line, or two smaller ones. */
    private fun title(c: Canvas, s: String, colour: Int) {
        val t = s.replace(Regex("\\s*[(\\[](feat|ft|from|with)\\b.*", RegexOption.IGNORE_CASE), "").substringBefore(" - ").trim().ifEmpty { s }
        fill.typeface = bold; fill.textSize = 84f
        if (fill.measureText(t) <= 390) return text(c, t, 276f, 84f, colour, bold)
        fill.textSize = 58f
        if (fill.measureText(t) <= 400) return text(c, t, 268f, 58f, colour, bold)
        val words = t.split(' '); var n = words.size
        while (n > 1 && fill.measureText(words.take(n).joinToString(" ")) > 400) n--
        text(c, fit(words.take(n).joinToString(" "), 58f, 400f), 236f, 58f, colour, bold)
        if (n < words.size) text(c, fit(words.drop(n).joinToString(" "), 58f, 390f), 294f, 58f, colour, bold)
    }

    private fun wayFoot(c: Canvas, k: DialModel.Card) {
        val l = look(k.kind); fill.typeface = bold; fill.textSize = 70f
        val left = 225 - (fill.measureText(k.big) + 66) / 2
        icon(c, l.icon, 350f, 2.3f, RED, left + 26)
        fill.color = IVORY; fill.textAlign = Paint.Align.LEFT; c.drawText(k.big, left + 66, 374f, fill); fill.textAlign = Paint.Align.CENTER
    }

    private fun alert(c: Canvas, icon: String, title: String, sub: String) {
        ring(c) { AMBER }
        glyph(c, icon, 225f, 140f, 1f, 13f, AMBER)
        text(c, title, 286f, 72f, AMBER, bold)
        text(c, sub, 344f, 46f, IVORY, semi)
    }

    /** One tick is 10 m; the last ten are the red zone. The leading tick fades instead of blinking off. */
    private fun sweep(c: Canvas, lit: Float) {
        ring(c) { i ->
            val on = (lit - i).coerceIn(0f, 1f)
            if (on == 0f) UNLIT else shade(UNLIT, if (i < 10) RED else IVORY, 0.3f + 0.7f * on)
        }
    }

    private inline fun ring(c: Canvas, colour: (Int) -> Int) {
        for (i in 0 until 60) {
            val five = i % 5 == 0
            c.save(); c.rotate(i * 6f, 225f, 225f)
            line.color = colour(i); line.strokeWidth = if (five) 8f else 6f
            c.drawLine(225f, 10f, 225f, if (five) 36f else 26f, line)
            c.restore()
        }
    }

    private fun glyph(c: Canvas, d: String, x: Float, y: Float, scale: Float, w: Float, colour: Int, alpha: Float = 1f) {
        c.save(); c.translate(x, y); c.scale(scale, scale)
        line.color = colour; line.alpha = (255 * alpha).toInt(); line.strokeWidth = w
        c.drawPath(paths.getOrPut(d) { svgPath(d) }, line)
        c.restore()
    }

    private fun text(c: Canvas, s: String, baseline: Float, size: Float, colour: Int, face: Typeface) {
        fill.typeface = face; fill.textSize = size; fill.color = colour
        c.drawText(s, 225f, baseline, fill)
    }

    private fun googlePicture(): Bitmap? {
        val raw = model.icon ?: return null
        if (raw === pictureOf) return picture
        if (raw.size != 48 * 48) return null
        val alpha = Bitmap.createBitmap(48, 48, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(raw)) }
        picture = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(alpha, Matrix(), Paint().apply { color = IVORY })
        }
        pictureOf = raw
        return picture
    }

    private fun shade(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    companion object {
        const val STALE_MS = 5_000L
        private const val GREEN = 0xFF7BE495.toInt()
        // The next screen refresh adds up to 16 ms, so this gives about 30 frames a second: smooth, and cooler than 60.
        private const val STILL_MS = 200L
        private const val FRAME_MS = 20L
        private const val WAKE_MS = 2_000L
        val IVORY = Color.parseColor("#F4EDDF"); val RED = Color.parseColor("#FF5A3C"); val AMBER = Color.parseColor("#FFC23D")
        val UNLIT = Color.parseColor("#3D382F"); val ROAD = Color.parseColor("#6A6356"); val MAIN = Color.parseColor("#A1988A")
        private const val PIN = "M0 60C-14 34 -40 14 -40 -14A40 40 0 0 1 40 -14C40 14 14 34 0 60ZM0 -16V-14"
        private const val WAY = "M0 54V-44M-38 -8L0 -48L38 -8"
        private const val HOUSE = "M-48 2L0 -42L48 2M-34 -8V44H34V-8"
        private const val LANE = "M-46 46L-18 -46M46 46L18 -46M0 40V22M0 6V-10M0 -24V-34"
        private const val DROP = "M0 -50C22 -18 36 0 36 16A36 36 0 1 1 -36 16C-36 0 -22 -18 0 -50Z"
        private const val CLOCK = "M0 -46A46 46 0 1 1 -0.1 -46ZM0 -24V2L18 14"
        private const val POINTER = "M0 -66L50 52L0 26L-50 52Z"
        private val BARS = floatArrayOf(34f, 70f, 108f, 62f, 124f, 84f, 48f, 96f, 40f)
        private val CREAM = Color.parseColor("#F0E4CB")
        private val LOOKS = mapOf(
            "pump" to Look(Color.parseColor("#C93A25"), CREAM, Color.parseColor("#FFD9C4"), "M5 20V5H13V20M3 20H15M13 10H16V16A2 2 0 0 0 20 16V9L17 6M7 9H11"),
            "home" to Look(Color.parseColor("#12382C"), CREAM, Color.parseColor("#E0B45C"), "M4 11L12 4L20 11V20H14V14H10V20H4Z"),
            "music" to Look(Color.parseColor("#4B1E4F"), CREAM, Color.parseColor("#F29BC0"), ""),
            "spot" to Look(Color.parseColor("#0F6B66"), CREAM, Color.parseColor("#A9E0D6"), "M12 21C10 17 5 14 5 9.5A7 7 0 0 1 19 9.5C19 14 14 17 12 21ZM12 9.5V9.6"))
        private const val TICK = "M-42 2L-12 34L44 -32"
        private const val CROSS = "M-32 -32L32 32M32 -32L-32 32"
        private const val PHONE = "M-26 -52H26V52H-26ZM-52 -46L52 46"
        private const val BATTERY = "M-54 -24H42V24H-54ZM56 -8V8M-28 0H-8"
        private const val HEAT = "M-14 6V-40A14 14 0 0 1 14 -40V6A28 28 0 1 1 -14 6ZM0 -20V28"
        /** Roundabouts and U-turns are left out on purpose: their shape depends on the junction. */
        private val ARROWS = mapOf(
            "right" to "M-36 58V-2Q-36 -30 -8 -30H40M10 -62L42 -30L10 2",
            "left" to "M36 58V-2Q36 -30 8 -30H-40M-10 -62L-42 -30L-10 2",
            "straight" to "M0 58V-52M-34 -20L0 -54L34 -20",
            "slight_right" to "M-24 58V16Q-24 0 -13 -11L32 -56M-14 -58H34V-10",
            "slight_left" to "M24 58V16Q24 0 13 -11L-32 -56M14 -58H-34V-10",
            "sharp_right" to "M-36 58V-34Q-36 -58 -16 -42L36 10M38 -36V12H-10",
            "sharp_left" to "M36 58V-34Q36 -58 16 -42L-36 10M-38 -36V12H10",
            "arrive" to PIN)
    }
}
