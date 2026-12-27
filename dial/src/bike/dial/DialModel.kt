package bike.dial

import android.os.SystemClock
import android.util.Base64
import bike.shared.MapPack
import bike.shared.Msg

/** What the dial shows. The watch and the phone's copy of it are fed the same messages. Main thread only. */
open class DialModel {
    var navId: String? = null
    var arrow: String? = null
    var distance: String? = null
    var road: String? = null
    var icon: ByteArray? = null      // 48 x 48 alpha, Google Maps' own arrow
    var iconKey: String? = null
    var level = 0
    var plugged = false
    var hot = false
    var heardAt = -60_000L           // last word from the phone, on the since-boot clock
    var unpluggedAt = -60_000L

    var pack: MapPack? = null
    private val joiner = MapPack.Joiner()
    var x = 0f; var y = 0f; var heading = 0f; var done = 0f
    var line = false                 // our route may be shown
    var poseAt = -60_000L
    var view = "auto"                // auto, map or arrow
    var arrowAt = 300
    var face = Faces.STRIPES               // the main screen, chosen on the phone
    var flipped = false              // one tap on the dial, until the next turn
    var kmh = 0f; var kmhAt = -60_000L

    var onChange: () -> Unit = {}
    fun changed() = onChange()

    /** Known to have been rolling within the last [ms]. */
    fun moving(ms: Long) = SystemClock.elapsedRealtime() - rolledAt < ms
    private var rolledAt = -600_000L

    /** The speed rides along with the once-a-second counter. */
    fun speed(v: Float?) { if (v != null) { kmh = v; kmhAt = SystemClock.elapsedRealtime(); if (v >= 5) rolledAt = kmhAt } }

    /** A known bump is coming; said again every second until passed, so a lost link cannot leave it standing. */
    fun bump(on: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (on) { if (!bumpNear) bumpSince = now; bumpAt = now } else bumpAt = -60_000
    }
    var bumpSince = 0L; private set
    private var bumpAt = -60_000L
    val bumpNear get() = SystemClock.elapsedRealtime() - bumpAt < 2_500

    // Info cards, opened with the button. They give way to a bump, and the view hides them close to a turn.
    class Card(val kind: String, val big: String, val sub: String, val dir: Float?)
    var cards = emptyList<Card>()
    var card = -1; private set
    private var cardAt = -60_000L
    var atHome = false; private set        // the main screen's own cards, not the ones about a ride
    val peeking get() = card >= 0 && SystemClock.elapsedRealtime() - cardAt < (if (atHome) HOME_CARD_MS else CARD_MS) && !bumpNear
    fun closeCards() { card = -1 }
    fun holdCard() { cardAt = SystemClock.elapsedRealtime() }
    fun openCards() { card = 0; cardAt = SystemClock.elapsedRealtime() }
    /** The next card, or none after the last. */
    fun nextCard() { card = if (card < cards.size - (if (atHome) 1 else 0)) card + 1 else -1; cardAt = SystemClock.elapsedRealtime() }     // the clock is one more than the phone sent

    /** Being shown the way to a pump or home: said again every second, so a lost link cannot leave it standing. */
    var way: Card? = null; private set
    private var wayAt = -60_000L
    val guided get() = way != null && navId == null && SystemClock.elapsedRealtime() - wayAt < 8_000

    var said: String? = null; private set
    var saidMore = ""; private set
    var saidWell = false; private set
    private var saidAt = -60_000L
    val saying get() = SystemClock.elapsedRealtime() - saidAt < 1_800
    fun say(s: String, more: String, well: Boolean) { said = s; saidMore = more; saidWell = well; saidAt = SystemClock.elapsedRealtime() }

    val mapReady get() = pack != null && SystemClock.elapsedRealtime() - poseAt < 6_000

    /** True if the message was for the dial. */
    fun take(m: Msg): Boolean {
        when (m.type) {
            "nav" -> {
                if (m["road"] != road) flipped = false
                if (atHome) { card = -1; atHome = false; cards = emptyList() }
                way = null
                arrow = m["arrow"]; distance = m["distance"]; road = m["road"]; navId = m["id"]
                if (m["iconKey"] != iconKey) { icon = null; iconKey = null }
            }
            "icon" -> { icon = m["data"]?.let { Base64.decode(it, Base64.NO_WRAP) }; iconKey = m["key"] }
            "navend" -> { arrow = null; distance = null; road = null; navId = null; icon = null; iconKey = null; flipped = false }
            "map" -> joiner.add(m)?.let { pack = it }
            "mapend" -> { pack = null; poseAt = -60_000 }
            "pos" -> if (m.int("map") == pack?.id) {
                x = m["x"]?.toFloatOrNull() ?: x; y = m["y"]?.toFloatOrNull() ?: y
                heading = m["h"]?.toFloatOrNull() ?: heading; done = m["rd"]?.toFloatOrNull() ?: 0f
                line = m.bool("line"); poseAt = SystemClock.elapsedRealtime()
            }
            "cards" -> { atHome = m.bool("home"); cards = (0 until (m.int("n") ?: 0)).mapNotNull { i -> m["c$i"]?.split('|')?.takeIf { it.size == 4 }?.let { Card(it[0], it[1], it[2], it[3].toFloatOrNull()) } } }
            "way" -> {
                if (!guided) { flipped = false; if (atHome) card = -1 }
                way = Card(m["kind"].orEmpty(), m["big"].orEmpty(), m["name"].orEmpty(), m["dir"]?.toFloatOrNull()); wayAt = SystemClock.elapsedRealtime()
            }
            "wayend" -> { way = null; flipped = false }
            "said" -> say(m["s"].orEmpty(), m["more"].orEmpty(), m.bool("ok"))
            "cfg" -> { m["view"]?.let { if (it != view) flipped = false; view = it }; arrowAt = m.int("arrowAt") ?: arrowAt; m["face"]?.let { if (it != face && atHome) card = -1; face = it } }
            else -> return false
        }
        return true
    }

    private companion object { const val CARD_MS = 6_000L; const val HOME_CARD_MS = 20_000L }
}
