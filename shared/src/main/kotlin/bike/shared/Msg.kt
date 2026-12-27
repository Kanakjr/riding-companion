package bike.shared

/** One message or log line: a type plus string fields, encoded on a single line. */
data class Msg(val type: String, val f: Map<String, String> = emptyMap()) {
    operator fun get(k: String): String? = f[k]
    fun long(k: String) = f[k]?.toLongOrNull()
    fun int(k: String) = f[k]?.toIntOrNull()
    fun bool(k: String) = f[k] == "true"
    fun with(vararg more: Pair<String, Any?>) = Msg(type, f + pack(more))

    fun encode(): String = buildString {
        append(esc(type))
        for ((k, v) in f) append('\t').append(esc(k)).append('=').append(esc(v))
    }

    companion object {
        fun of(type: String, vararg fields: Pair<String, Any?>) = Msg(type, pack(fields))
        private fun pack(a: Array<out Pair<String, Any?>>) =
            a.filter { it.second != null }.associate { it.first to it.second.toString() }

        private fun esc(s: String) = buildString {
            for (c in s) when (c) {
                '\\' -> append("\\\\"); '\t' -> append("\\t"); '\n' -> append("\\n")
                '\r' -> append("\\r"); '=' -> append("\\e"); else -> append(c)
            }
        }

        private fun unesc(s: String) = buildString {
            var i = 0
            while (i < s.length) {
                val c = s[i++]
                if (c != '\\' || i >= s.length) { append(c); continue }
                append(when (val n = s[i++]) { 't' -> '\t'; 'n' -> '\n'; 'r' -> '\r'; 'e' -> '='; else -> n })
            }
        }

        fun decode(line: String): Msg? {
            if (line.isBlank()) return null
            val parts = line.split('\t')
            val fields = LinkedHashMap<String, String>()
            for (p in parts.drop(1)) {
                val i = p.indexOf('=')
                if (i < 0) return null
                fields[unesc(p.substring(0, i))] = unesc(p.substring(i + 1))
            }
            return Msg(unesc(parts[0]), fields)
        }
    }
}
