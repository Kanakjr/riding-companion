package bike.shared

/** Reading petrol pumps out of the offline map. */
object Pumps {
    /** The map keeps other languages behind the name: "Name\ren\bEnglish name". The plain one comes first when there is one. */
    fun name(raw: String?): String? = raw?.split('\r')?.map { it.substringAfter('\b').trim() }?.firstOrNull { it.isNotEmpty() }

    /** Gas for cars and kitchens is no use to a petrol bike. */
    fun petrol(name: String?): Boolean = name == null || PETROL.containsMatchIn(name) || !GAS.containsMatchIn(name)

    /** "Corner Petrol Pump (HP)" says "pump" on a card that already shows a pump. */
    fun short(name: String?): String = name?.replace(WORDS, " ")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.length > 1 } ?: "Petrol pump"

    private val PETROL = Regex("petrol|diesel|\\bfuels?\\b", RegexOption.IGNORE_CASE)
    private val GAS = Regex("\\b(cng|lpg|igl|mgl|mngl|gas|ev|charging)\\b", RegexOption.IGNORE_CASE)
    private val WORDS = Regex("\\bpetrol\\s+(pump|station|stations)\\b|\\bpump\\b|\\([^)]*\\)", RegexOption.IGNORE_CASE)
}
