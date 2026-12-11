package com.drclaude.data

data class EmergencyLine(val number: String, val fr: String, val es: String) {
    /** 915620420 reads "915 620 420"; short numbers as they are. */
    val shown: String get() = if (number.length == 9) number.chunked(3).joinToString(" ") else number
}

/**
 * The numbers to call besides 112, which works in the whole European Union and on every mobile phone. Only numbers
 * published for the WHOLE country, checked on 2026-12-11 with the public services that run them. None of the regional ones:
 * a number that does not answer where the phone is would cost the minute that matters.
 */
object EmergencyNumbers {
    private val SPAIN = listOf(
        EmergencyLine("091", "Police nationale", "Policía Nacional"),
        EmergencyLine("062", "Garde civile", "Guardia Civil"),
        EmergencyLine("092", "Police locale", "Policía Local"),
        EmergencyLine("915620420", "Poison, produit avalé", "Intoxicaciones"),
        EmergencyLine("900202010", "Aide aux enfants (ANAR)", "Ayuda a niños (ANAR)"),
        EmergencyLine("024", "Idées noires, suicide", "Conducta suicida"),
        EmergencyLine("017", "Problème sur Internet", "Problemas en Internet"),
    )
    private val FRANCE = listOf(
        EmergencyLine("15", "Samu", "Ambulancia (Samu)"),
        EmergencyLine("18", "Pompiers", "Bomberos"),
        EmergencyLine("17", "Police", "Policía"),
        EmergencyLine("119", "Enfance en danger", "Infancia en peligro"),
        EmergencyLine("3018", "Harcèlement, Internet", "Acoso, Internet"),
        EmergencyLine("3114", "Idées noires, suicide", "Conducta suicida"),
    )

    /** ISO country of the network. Elsewhere, 112 alone. */
    fun of(country: String): List<EmergencyLine> = when (country.uppercase()) {
        "ES" -> SPAIN
        "FR" -> FRANCE
        else -> emptyList()
    }
}

data class Relative(val name: String, val number: String)

/** Kept as one line per person, the name and the number between a tab. */
object Relatives {
    const val MAX = 4

    /** Null while there is not enough of it to call. */
    fun of(name: String, number: String): Relative? {
        val n = name.filter { it >= ' ' }.trim().take(30)
        val d = number.filter { it.isDigit() || it == '+' }
        return if (n.isNotEmpty() && d.count { it.isDigit() } in 3..15 && d.lastIndexOf('+') <= 0) Relative(n, d) else null
    }

    fun encode(list: List<Relative>): String = list.joinToString("\n") { "${it.name}\t${it.number}" }

    fun decode(s: String): List<Relative> = s.lines().mapNotNull { l ->
        l.split('\t').takeIf { it.size == 2 }?.let { of(it[0], it[1]) }
    }
}
