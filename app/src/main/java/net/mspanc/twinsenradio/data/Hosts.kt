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

    /** One presenter at a time, each for a chosen number of seconds, round and round. */
    ROTATE("Po jednej osobie na zmianę");

    companion object {
        val LABELS get() = entries.map { it.label }

        fun at(index: Int, default: HostsFormat = FULL) = entries.getOrElse(index) { default }
    }
}

object Hosts {

    /**
     * How long each presenter stays up in [HostsFormat.ROTATE], unless the
     * user chose otherwise. The AID redraws every two seconds without a
     * flicker, the HDU now and then flickers (user, 17.11.2026) - hence a
     * setting per screen, see Prefs.HOSTS_ROTATE_CHOICES.
     */
    const val DEFAULT_STEP_MS = 2_000L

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
     *   only [HostsFormat.ROTATE] reads it, to pick whose turn it is - one turn
     *   every [stepMs], on the clock's own marks of that length. Every
     *   name but the last keeps its comma - "Mateusz Andruszkiewicz," - so the
     *   line reads as a list that goes on rather than as the whole of it.
     */
    fun format(text: String, format: HostsFormat, clockMs: Long = 0L, stepMs: Long = DEFAULT_STEP_MS): String {
        val names = split(text)
        if (names.size < 2) return text.trim()
        return when (format) {
            HostsFormat.FULL -> names.joinToString(SEPARATOR)
            HostsFormat.INITIALS -> names.joinToString(SEPARATOR) { initialled(it, ". ") }
            HostsFormat.INITIALS_TIGHT -> names.joinToString(SEPARATOR) { initialled(it, ".") }
            HostsFormat.ROTATE -> {
                val i = ((clockMs / stepMs.coerceAtLeast(1L)) % names.size).toInt()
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

    /**
     * How long until the next turn on a clock reading [clockMs] - just past
     * the mark, so a redraw lands inside the new turn rather than at its edge.
     */
    fun untilNextTurn(clockMs: Long, stepMs: Long): Long {
        val step = stepMs.coerceAtLeast(1L)
        return step - clockMs % step + 20
    }

    private val SPLIT = Regex("""\s*(?:,|;|&|\s+i\s+)\s*""")

    /** A capitalised word of letters, with a hyphen or apostrophe inside at most. */
    private val PERSON_WORD = Regex("""\p{Lu}[\p{L}'’-]*""")
}
