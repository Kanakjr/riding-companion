package bike.shared

/** Best-effort reading of the text in a Google Maps navigation notification (English). */
object Nav {
    data class Turn(val arrow: String?, val distance: String?, val road: String?)

    private val DISTANCE = Regex("""(?<![\w.,])(\d+(?:[.,]\d+)?)\s?(km|mi|ft|yd|m)\b""")

    fun arrowFor(text: String): String? {
        val t = text.lowercase()
        fun has(vararg w: String) = w.any { Regex("\\b$it\\b").containsMatchIn(t) }
        return when {
            has("u-turn", "uturn") -> "uturn"
            has("roundabout", "rotary") -> "roundabout"
            has("slight left", "keep left", "bear left") -> "slight_left"
            has("slight right", "keep right", "bear right") -> "slight_right"
            has("sharp left") -> "sharp_left"
            has("sharp right") -> "sharp_right"
            has("left") -> "left"
            has("right") -> "right"
            has("arrive", "arrived", "destination") -> "arrive"
            has("continue", "straight", "head") -> "straight"
            else -> null
        }
    }

    /** [texts] are title first, then body text, then any other lines. */
    fun parse(texts: List<String>): Turn {
        val clean = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val primary = clean.take(2)
        val distance = primary.firstNotNullOfOrNull { DISTANCE.find(it)?.value }
        // The road is the first title/body line that says more than the distance.
        val road = primary.map { line ->
            var s = line
            if (distance != null) s = s.replace(distance, "")
            s.trim(' ', '-', '–', '—', '·', ',', ':')
        }.firstOrNull { it.length > 1 }
        return Turn(clean.firstNotNullOfOrNull { arrowFor(it) }, distance, road)
    }

    /** "650 m" or "1.2 km" in metres; null for anything else. */
    fun metres(distance: String?): Int? {
        val m = Regex("""^(\d+(?:[.,]\d+)?)\s?(km|m)$""").find(distance?.trim() ?: return null) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDouble()
        return Math.round(if (m.groupValues[2] == "km") n * 1000 else n).toInt()
    }

    /** Number and unit to draw. [raw] is used as it stands when it is not metric. */
    fun show(metres: Int?, raw: String?): Pair<String, String> = when {
        metres == null -> (raw?.trim() ?: "-").split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        metres < 15 -> "Now" to ""
        metres >= 1000 -> (Math.round(metres / 100.0) / 10.0).toString() to "km"
        metres < 98 -> (Math.round(metres / 5.0) * 5).toString() to "m"
        metres >= 995 -> "1.0" to "km"
        else -> (Math.round(metres / 10.0) * 10).toString() to "m"
    }

    private val EXIT = Regex("""\b(\d+)(?:st|nd|rd|th) exit\b""", RegexOption.IGNORE_CASE)
    private val INSTRUCTION = Regex("""^(?:turn|keep|bear|slight|sharp|make|continue|head|merge|take|go|at|use|stay|exit)\b.*?\b(?:onto|on|towards?|to stay on)\s+""", RegexOption.IGNORE_CASE)
    private val BARE = Regex("""^(?:turn|keep|bear|slight|sharp|make a|continue|head|go)\b(?: (?:left|right|straight|u-turn|north|south|east|west|slight|sharp|northeast|northwest|southeast|southwest))*$""", RegexOption.IGNORE_CASE)

    /** The arrow already says "turn right", so keep only the exit number or the road. */
    fun shortRoad(road: String): String {
        val s = road.trim()
        EXIT.find(s)?.let { return "Exit ${it.groupValues[1]}" }
        if (BARE.matches(s)) return ""
        return s.replace(INSTRUCTION, "").replace(Regex("\\bRoad\\b"), "Rd").trim()
    }

    /** Arrows the watch draws itself; the others need Google's picture. */
    val DRAWN = setOf("left", "right", "straight", "slight_left", "slight_right", "sharp_left", "sharp_right", "arrive")

    fun glyph(arrow: String?) = when (arrow) {
        "left" -> "←"; "right" -> "→"; "slight_left" -> "↖"; "slight_right" -> "↗"
        "straight" -> "↑"; "sharp_left" -> "↙"; "sharp_right" -> "↘"; "uturn" -> "↶"; "roundabout" -> "↻"; "arrive" -> "◎"; else -> "?"
    }
}
