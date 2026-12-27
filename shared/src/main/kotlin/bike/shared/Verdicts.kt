package bike.shared

/**
 * Every pass/fail answer is worked out from the log alone, so it survives app restarts
 * and can be re-checked from an export. Each Msg carries "t" (phone clock, ms).
 */
object Verdicts {
    enum class Status { WAITING, PASS, FAIL, INCONCLUSIVE }
    data class Result(val test: String, val status: Status, val detail: String)

    const val SOAK_MS = 30 * 60_000L
    const val ON_MS = 30 * 60_000L
    const val HEAT_MS = 45 * 60_000L
    const val STOP_C = 45.0
    const val DROP_MS = 3_000L
    const val BAD_DROP_MS = 10_000L
    const val RECONNECT_MS = 10_000L
    const val HEARTBEAT_GAP_MS = 90_000L
    const val FLAT_LEVEL = 5

    private val Msg.t get() = long("t") ?: 0L
    private fun min(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

    private data class Run(val start: Msg, val end: Long, val open: Boolean, val events: List<Msg>) {
        val length get() = end - start.t
    }

    /** The latest run of [name]: from "<name>_start" to "<name>_stop", or to now if still running. */
    private fun lastRun(log: List<Msg>, name: String, now: Long, cap: Long = Long.MAX_VALUE / 2): Run? {
        val start = log.lastOrNull { it.type == "${name}_start" } ?: return null
        val stop = log.firstOrNull { it.type == "${name}_stop" && it.t >= start.t }
        val end = minOf(stop?.t ?: now, start.t + cap)
        return Run(start, end, stop == null && now < start.t + cap, log.filter { it.t in start.t..end }.sortedBy { it.t })
    }

    /** Gaps longer than [DROP_MS] between counter replies, including the two ends of the run. */
    fun drops(events: List<Msg>, from: Long, to: Long): List<Long> {
        val times = listOf(from) + events.filter { it.type == "pong" }.map { it.t }.sorted() + to
        return times.zipWithNext { a, b -> b - a }.filter { it > DROP_MS }
    }

    fun soak(log: List<Msg>, now: Long): Result {
        val name = "1a Two watches, 30 min"
        val r = lastRun(log, "soak", now, SOAK_MS) ?: return Result(name, Status.WAITING, "Not started")
        val gaps = drops(r.events, r.start.t, r.end)
        val worst = gaps.maxOrNull() ?: 0
        val newerDrops = r.events.count { it.type == "newer_down" }
        val seen = r.start["newer"] == "connected"
        val answer = log.lastOrNull { it.type == "newer_answer" && it.t >= r.start.t }?.get("stayed")
        val info = "${min(r.length)} · ${gaps.size} drops, worst ${worst / 1000}s · newer watch drops $newerDrops"
        val status = when {
            worst > BAD_DROP_MS || answer == "no" -> Status.FAIL
            newerDrops > 0 -> if (answer == "yes") Status.INCONCLUSIVE else Status.FAIL
            r.length < SOAK_MS -> if (r.open) Status.WAITING else Status.INCONCLUSIVE
            !seen && answer != "yes" -> Status.INCONCLUSIVE
            else -> Status.PASS
        }
        val hint = when {
            status == Status.INCONCLUSIVE && newerDrops > 0 -> " · Android reported a drop you did not see: check transport in the log"
            status == Status.INCONCLUSIVE && r.length >= SOAK_MS -> " · couldn't see the newer watch: answer below"
            !seen && answer == "yes" -> " · newer watch by your answer"
            else -> ""
        }
        return Result(name, status, info + hint)
    }

    fun walk(log: List<Msg>, now: Long): Result {
        val name = "1b Walk away and back"
        val r = lastRun(log, "walk", now) ?: return Result(name, Status.WAITING, "Not started")
        val firstDrop = r.events.firstOrNull { it.type == "link_down" }
            ?: return Result(name, if (r.open) Status.WAITING else Status.INCONCLUSIVE, "Link has not dropped yet: walk further")
        val back = r.events.firstOrNull { it.type == "im_back" && it.t > firstDrop.t }
            ?: return Result(name, Status.WAITING, "Dropped. When you are back, press I'M BACK")
        val lastBefore = r.events.lastOrNull { (it.type == "link_down" || it.type == "link_up") && it.t <= back.t }
        val took = if (lastBefore?.type == "link_up") 0L else {
            val up = r.events.firstOrNull { it.type == "link_up" && it.t > back.t }
            if (up == null) return Result(name, if (now - back.t > RECONNECT_MS) Status.FAIL else Status.WAITING,
                "Not reconnected ${(now - back.t) / 1000}s after I'm back")
            up.t - back.t
        }
        fun s(ms: Long) = "%.1f".format(ms / 1000.0) + "s"
        val relink = r.events.firstOrNull { it.type == "link_up" && it.t > firstDrop.t }
        val seenPhone = r.events.lastOrNull { it.type == "seen_phone" && relink != null && it.t in firstDrop.t..relink.t }
        val times = (relink?.let { " · link was down ${s(it.t - firstDrop.t)}" } ?: "") +
            (if (seenPhone != null && relink != null) ", ${s(relink.t - seenPhone.t)} from seeing the phone to live" else "")
        return Result(name, if (took < RECONNECT_MS) Status.PASS else Status.FAIL,
            (if (took == 0L) "Already reconnected when you pressed I'm back" else "Reconnected ${s(took)} after I'm back") + times)
    }

    private val BAD_UI = setOf("ui_pause", "ui_stop", "focus_lost", "screen_off")

    fun alwaysOn(log: List<Msg>, now: Long): Result {
        val name = "2 Always on, 30 min"
        val r = lastRun(log, "on", now, ON_MS) ?: return Result(name, Status.WAITING, "Not started")
        val bad = r.events.filter { it.type in BAD_UI }
        val saver = r.events.count { it.type == "power_save" && it.bool("on") }
        val beats = r.events.filter { it.type == "beat" }
        val notFront = beats.count { !(it.bool("resumed") && it.bool("focus") && it.bool("interactive")) }
        val times = listOf(r.start.t) + beats.map { it.t } + r.end
        val gap = times.zipWithNext { a, b -> b - a }.maxOrNull() ?: 0
        val info = "${min(r.length)} · ${beats.size} heartbeats, longest gap ${gap / 1000}s" +
            (if (notFront > 0) " · $notFront heartbeats with the app not in front" else "") +
            (if (bad.isNotEmpty()) " · " + bad.groupingBy { it.type }.eachCount() else "") +
            (if (saver > 0) " · battery saver came on" else "")
        val unplugged = beats.count { it["plugged"] == "false" }
        val status = when {
            bad.isNotEmpty() || notFront > 0 -> Status.FAIL
            r.open && r.length < ON_MS -> Status.WAITING
            r.length < ON_MS -> Status.INCONCLUSIVE
            gap > HEARTBEAT_GAP_MS -> Status.INCONCLUSIVE   // may still be waiting for backfill
            unplugged > 0 -> Status.INCONCLUSIVE
            else -> Status.PASS
        }
        return Result(name, status, info + if (unplugged > 0) " · off the charger for $unplugged heartbeats" else "")
    }

    data class HeatRun(val label: String, val air: Double?, val length: Long, val samples: Int,
                       val max: Double?, val last: Double?, val status: Status) {
        val rise get() = if (max != null && air != null) max - air else null
    }

    fun heatRuns(log: List<Msg>, now: Long): List<HeatRun> {
        return log.filter { it.type == "heat_start" }.map { start ->
            val stop = log.firstOrNull { it.type == "heat_stop" && it.t >= start.t }
            val next = log.firstOrNull { it.type == "heat_start" && it.t > start.t }
            val end = minOf(stop?.t ?: now, next?.t ?: now)
            val s = log.filter { it.type == "sample" && it.t in start.t..end }.sortedBy { it.t }
            val temps = s.mapNotNull { it["temp"]?.toDoubleOrNull() }
            val max = temps.maxOrNull()
            val minutes = s.filter { it["why"] == "minute" }.size
            val status = when {
                max != null && max >= STOP_C -> Status.FAIL
                end - start.t < HEAT_MS -> if (stop == null && next == null) Status.WAITING else Status.INCONCLUSIVE
                minutes < 43 -> Status.INCONCLUSIVE
                else -> Status.PASS
            }
            HeatRun(start["label"].orEmpty(), start["air"]?.toDoubleOrNull(), end - start.t, s.size, max, temps.lastOrNull(), status)
        }
    }

    fun heat(log: List<Msg>, now: Long): Result {
        val name = "3 Heat, 45 min runs"
        val runs = heatRuns(log, now)
        if (runs.isEmpty()) return Result(name, Status.WAITING, "No runs yet")
        val text = runs.joinToString("\n") { r ->
            "${r.status} ${r.label} · ${min(r.length)} · max ${r.max ?: "-"}°C" +
                (r.rise?.let { " · +%.1f over air".format(it) } ?: "")
        }
        val status = when {
            runs.any { it.status == Status.FAIL } -> Status.FAIL
            runs.last().status != Status.PASS -> runs.last().status
            else -> Status.PASS
        }
        return Result(name, status, text)
    }

    /** One line per (trigger, method, overlay permission) combination that was tried. */
    fun startAttempts(log: List<Msg>): Map<String, Boolean> {
        val out = LinkedHashMap<String, Boolean>()
        val results = log.filter { it.type == "start_result" }.sortedBy { it.t }
        for (r in results) {
            val key = "${r["trigger"]} + ${r["method"]}" + if (r.bool("overlay")) " (overlay allowed)" else " (no overlay)"
            out[key] = r.bool("ok")
            if (r.bool("opened") && !r.bool("ok")) out["$key, opened then covered"] = false
        }
        return out
    }

    fun selfStart(log: List<Msg>): Result {
        val name = "4 Starts by itself"
        val a = startAttempts(log)
        if (a.isEmpty()) return Result(name, Status.WAITING, "No attempts yet")
        val boot = a.any { it.key.startsWith("boot") && it.value }
        val power = a.any { it.key.startsWith("power") && it.value }
        val text = a.entries.joinToString("\n") { (if (it.value) "worked  " else "did not  ") + it.key }
        val tried = { p: String -> a.keys.any { it.startsWith(p) } }
        val status = when {
            boot && power -> Status.PASS
            tried("boot") && tried("power") -> Status.FAIL
            else -> Status.WAITING
        }
        return Result(name, status, text)
    }

    fun maps(log: List<Msg>): Result {
        val name = "5 Google Maps"
        val seen = log.filter { it.type == "maps" }
        if (seen.isEmpty()) return Result(name, Status.WAITING, "No Maps navigation notification seen yet")
        fun complete(m: Msg) = (m.bool("icon") || m["arrow"] != null) && m["distance"] != null && m["road"] != null
        val good = seen.filter(::complete)
        val shown = log.filter { it.type == "nav_shown" }.mapNotNull { it["nav"] }.toSet()
        val delivered = good.count { it["id"] in shown }
        val last = seen.last()
        val info = "${seen.size} read, ${good.size} complete, $delivered shown on watch\n" +
            "last: arrow ${last["arrow"] ?: if (last.bool("icon")) "picture" else "MISSING"}, " +
            "distance ${last["distance"] ?: "MISSING"}, road ${last["road"] ?: "MISSING"}"
        val status = when {
            delivered > 0 -> Status.PASS
            good.isEmpty() -> Status.FAIL
            else -> Status.WAITING
        }
        return Result(name, status, info)
    }

    fun flat(log: List<Msg>): Result {
        val name = "6 Flat start"
        val mark = log.lastOrNull { it.type == "flat_on_charger" }
            ?: return Result(name, Status.WAITING, "Press the button when the empty watch goes on the charger")
        val after = log.filter { it.t >= mark.t }.sortedBy { it.t }
        val gaveUp = after.any { it.type == "flat_gave_up" }
        val boot = after.firstOrNull { it.type == "boot" } ?: return if (gaveUp)
            Result(name, Status.FAIL, "You reported it did not come back: no restart was logged")
            else Result(name, Status.WAITING, "Waiting for the watch to come back")
        val contact = after.firstOrNull { it.type == "link_up" }
        val opened = after.firstOrNull { it.type == "start_result" && it["trigger"] == "boot" }
        val level = boot.int("lastLevel")
        val info = "booted ${min(boot.t - mark.t)} after charger" +
            (contact?.let { ", linked at ${min(it.t - mark.t)}" } ?: "") +
            ", last level before off ${level ?: "?"}%" +
            (opened?.let { if (it.bool("ok")) ", app opened by itself" else ", app did NOT open by itself" } ?: "")
        val status = when {
            contact == null && gaveUp -> Status.FAIL
            level == null || level > FLAT_LEVEL -> Status.INCONCLUSIVE
            contact == null -> Status.WAITING
            else -> Status.PASS
        }
        return Result(name, status, info)
    }

    fun all(log: List<Msg>, now: Long) = listOf(
        soak(log, now), walk(log, now), alwaysOn(log, now), heat(log, now), selfStart(log), maps(log), flat(log))
}
