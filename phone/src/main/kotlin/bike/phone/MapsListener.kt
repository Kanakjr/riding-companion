package bike.phone

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import bike.shared.Nav
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Reads Google Maps' notification only; every other app's is ignored. Logs all it holds. The same permission lets [Cards] see the song. */
class MapsListener : NotificationListenerService() {
    private var lastKey: String? = null
    private var lastDump = ""

    override fun onListenerConnected() {
        Events.init(this)
        Events.add("listener_connected")
        activeNotifications?.forEach(::onNotificationPosted)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key != lastKey) return
        lastKey = null
        current = null; arrive = null; left = null; exit = null
        Events.add("maps_removed")
        BridgeService.instance?.endNav()
        Ride.ended()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != MAPS) return
        Ride.init(this)
        val n = sbn.notification
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val navigation = n.category == Notification.CATEGORY_NAVIGATION
        val views = viewContents(n)
        val icon = (n.getLargeIcon() ?: n.extras.getParcelable("android.largeIcon") as? Icon)?.let(::render)
            ?: views.second
        dump(sbn, views.first, icon)
        if (!ongoing && !navigation) return

        val extras = listOf("android.title", "android.text", "android.title.big", "android.bigText", "android.subText")
            .mapNotNull { n.extras.getCharSequence(it)?.toString() }
        val turn = Nav.parse(extras.ifEmpty { views.first })
        val alpha = icon?.let(::alpha48)
        if (turn.arrow == null && turn.distance == null && alpha == null) return      // "Starting navigation…"
        val iconKey = alpha?.let { hash(it) }
        val id = System.currentTimeMillis().toString()
        val fields = buildMap {
            put("id", id)
            turn.arrow?.let { put("arrow", it) }
            turn.distance?.let { put("distance", it) }
            turn.road?.let { put("road", it) }
            if (alpha != null) { put("iconKey", iconKey!!); put("icon", Base64.encodeToString(alpha, Base64.NO_WRAP)) }
        }
        val old = current
        lastKey = sbn.key
        val max = n.extras.getInt("android.progressMax"); left = if (max > 0) max - n.extras.getInt("android.progress") else null
        arrive = n.extras.getCharSequence("android.subText")?.let { Regex("""\d{1,2}:\d{2}""").find(it)?.value }
        exit = n.actions?.firstOrNull { it.title?.startsWith("Exit") == true }?.actionIntent
        // Maps reposts often; only a change is news.
        if (old != null && listOf("arrow", "distance", "road", "iconKey").all { old[it] == fields[it] }) return
        current = fields
        Events.add("maps", "id" to id, "arrow" to turn.arrow, "distance" to turn.distance, "road" to turn.road,
            "icon" to (alpha != null), "iconKey" to iconKey, "navigationCategory" to navigation)
        BridgeService.instance?.sendNav(fields)
        Ride.navigated(old != null && turn.arrow != "straight" && (old["arrow"] != turn.arrow || old["road"] != turn.road))
    }

    /** Custom layouts keep their text and arrow inside RemoteViews, so build them and look. */
    @Suppress("DEPRECATION")
    private fun viewContents(n: Notification): Pair<List<String>, Bitmap?> {
        val remote = n.bigContentView ?: n.contentView ?: return emptyList<String>() to null
        return try {
            val maps = createPackageContext(MAPS, 0)
            val root = remote.apply(maps, FrameLayout(maps))
            val texts = ArrayList<String>()
            var picture: Bitmap? = null
            fun walk(v: View) {
                if (v is TextView && v.text.isNotBlank()) texts.add(v.text.toString())
                if (v is android.widget.ImageView && picture == null) v.drawable?.let { d ->
                    if (d.intrinsicWidth >= 48) picture = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also {
                        d.setBounds(0, 0, 96, 96); d.draw(Canvas(it))
                    }
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(root)
            texts to picture
        } catch (e: Exception) {
            listOf("(could not open custom view: ${e.javaClass.simpleName})") to null
        }
    }

    private fun render(icon: Icon): Bitmap? {
        val d = try { icon.loadDrawable(createPackageContext(MAPS, 0)) } catch (e: Exception) {
            Events.add("maps_icon_error", "error" to e.toString()); null
        } ?: return null
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 96, 96)
        d.draw(Canvas(b))
        return b
    }

    /** 48 x 48 shape of the arrow: its transparency, or its contrast if it has a solid background. */
    private fun alpha48(source: Bitmap): ByteArray {
        val b = Bitmap.createScaledBitmap(source, 48, 48, true)
        val px = IntArray(48 * 48).also { b.getPixels(it, 0, 48, 0, 0, 48, 48) }
        val solid = px.count { it ushr 24 > 250 } > px.size * 9 / 10
        fun light(p: Int) = ((p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)) / 10
        val back = light(px[0])
        return ByteArray(px.size) {
            (if (solid) (kotlin.math.abs(light(px[it]) - back) * 2).coerceAtMost(255) else px[it] ushr 24).toByte()
        }
    }

    private fun hash(b: ByteArray) =
        MessageDigest.getInstance("SHA-1").digest(b).take(4).joinToString("") { "%02x".format(it) }

    private fun dump(sbn: StatusBarNotification, viewTexts: List<String>, icon: Bitmap?) {
        val n = sbn.notification
        val body = buildString {
            appendLine("id=${sbn.id} tag=${sbn.tag} channel=${n.channelId} category=${n.category} flags=0x${n.flags.toString(16)}")
            appendLine("smallIcon=${n.smallIcon} largeIcon=${n.getLargeIcon()} ticker=${n.tickerText}")
            appendLine("contentView=${n.contentView != null} bigContentView=${n.bigContentView != null}")
            appendLine("actions=${n.actions?.map { it.title }}")
            describe(n.extras, "extras.")
            n.smallIcon?.let { savePicture("smallIcon", render(it)) }
            viewTexts.forEach { appendLine("view text: $it") }
            if (icon != null) {
                val key = hash(alpha48(icon))
                appendLine("picture=$key")
                val folder = File(Events.dir, "icons").apply { mkdirs() }
                val f = File(folder, "$key.png")
                if (!f.exists()) f.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        if (body == lastDump) return
        lastDump = body
        val f = File(Events.dir, "maps-dump.txt")
        if (f.length() < 5_000_000) {
            f.appendText("--- ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())}\n$body")
        }
    }

    /** Saved under its key so the export shows which field held which picture. */
    private fun StringBuilder.savePicture(key: String, b: Bitmap?) {
        if (b == null) return
        val name = key.replace(Regex("[^A-Za-z0-9]+"), "_") + "-" + hash(alpha48(b))
        appendLine("saved picture icons/$name.png")
        val f = File(File(Events.dir, "icons").apply { mkdirs() }, "$name.png")
        if (!f.exists() && (f.parentFile?.list()?.size ?: 0) < 300) {
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun StringBuilder.describe(b: Bundle, prefix: String) {
        for (k in b.keySet().sorted()) {
            @Suppress("DEPRECATION") val v = b.get(k)
            val items: List<Any?>? = when (v) { is Array<*> -> v.toList(); is List<*> -> v; else -> null }
            when {
                v is Bundle -> describe(v, "$prefix$k.")
                items != null && items.any { it is Bundle } ->
                    items.forEachIndexed { i, item -> if (item is Bundle) describe(item, "$prefix$k[$i].") }
                else -> {
                    appendLine("$prefix$k (${v?.javaClass?.simpleName}) = ${items ?: v}")
                    if (v is Icon) savePicture("$prefix$k", render(v))
                    if (v is Bitmap) savePicture("$prefix$k", v)
                }
            }
        }
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"
        var current: Map<String, String>? = null
        var arrive: String? = null; private set      // "11:14"
        var left: Int? = null; private set           // metres to go, by Google's count
        private var exit: android.app.PendingIntent? = null

        /** Presses Google Maps' own "Exit navigation". */
        fun stop() { try { exit?.send() } catch (e: android.app.PendingIntent.CanceledException) { }; exit = null }
    }
}
