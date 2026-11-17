package net.mspanc.twinsenradio.data

/**
 * How the presenters from the programme guide are written on a line.
 *
 * The AID's middle line holds one name and a half (user, 17.11.2026): "Mateusz
 * Andruszkiewicz, Weronika Wawrzkowicz" is cut, "Marcin Lukawski" fits. The
 * line cannot scroll, so the choices are to shorten the names or to show them
 * one at a time.
 *
 * Stored as an ordinal; new entries go on the end.
 */
enum class HostsFormat(val label: String) {
    FULL("Imiona i nazwiska w całości"),

    /** One presenter in full; two or more as "W. Mann, M. Mann". */
    INITIALS("Przy kilku osobach inicjał imienia: „W. Mann, M. Mann”"),

    /** The same without the space after the dot: "W.Mann, M.Mann". */
    INITIALS_TIGHT("Przy kilku osobach inicjał bez spacji: „W.Mann, M.Mann”"),

    /** One presenter at a time, each for [Hosts.ROTATE_MS], round and round. */
    ROTATE("Po jednej osobie, co 2 sekundy, na zmianę");

    companion object {
        val LABELS get() = entries.map { it.label }

        fun at(index: Int, default: HostsFormat = FULL) = entries.getOrElse(index) { default }
    }
}

object Hosts {

    /** How long each presenter stays up in [HostsFormat.ROTATE]. */
    const val ROTATE_MS = 2_000L

    private const val SEPARATOR = ", "

    /**
     * The presenters one by one. RNS's guide separates them with commas
     * ("Jan Janczy, Tomasz Lawnicki, Patryk Rabiega, Damian Kwiek"), Radio 357
     * names one; "&", ";" and a standalone " i " are taken as separators too,
     * should a guide ever use them.
     */
    fun split(text: String): List<String> =
        text.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }

    /** Whether [text] in [format] changes with time - and so needs refreshing. */
    fun rotates(text: String, format: HostsFormat): Boolean =
        format == HostsFormat.ROTATE && split(text).size > 1

    /**
     * [text] as [format] writes it.
     *
     * @param clockMs a monotonic clock ([android.os.SystemClock.elapsedRealtime]);
     *   only [HostsFormat.ROTATE] reads it, to pick whose turn it is. Every
     *   name but the last keeps its comma - "Mateusz Andruszkiewicz," - so the
     *   line reads as a list that goes on rather than as the whole of it.
     */
    fun format(text: String, format: HostsFormat, clockMs: Long = 0L): String {
        val names = split(text)
        if (names.size < 2) return text.trim()
        return when (format) {
            HostsFormat.FULL -> names.joinToString(SEPARATOR)
            HostsFormat.INITIALS -> names.joinToString(SEPARATOR) { initialled(it, ". ") }
            HostsFormat.INITIALS_TIGHT -> names.joinToString(SEPARATOR) { initialled(it, ".") }
            HostsFormat.ROTATE -> {
                val i = ((clockMs / ROTATE_MS) % names.size).toInt()
                if (i < names.size - 1) names[i] + "," else names[i]
            }
        }
    }

    /**
     * "Agnieszka Lipka-Barnett" -> "A. Lipka-Barnett"; "Jan Maria Rokita" ->
     * "J. M. Rokita". Only what looks like a person's name: the guide also
     * carries "Donny Hathaway Live (1972)" and "Dominika Czajkowska Quartet" in
     * that field, and "D. H. Live (1972)" would be nobody.
     */
    private fun initialled(name: String, dot: String): String {
        val words = name.split(Regex("\\s+"))
        if (words.size !in 2..3 || words.any { !PERSON_WORD.matches(it) }) return name
        return words.dropLast(1).joinToString("") { it.first() + dot } + words.last()
    }

    private val SPLIT = Regex("""\s*(?:,|;|&|\s+i\s+)\s*""")

    /** A capitalised word of letters, with a hyphen or apostrophe inside at most. */
    private val PERSON_WORD = Regex("""\p{Lu}[\p{L}'’-]*""")
}
