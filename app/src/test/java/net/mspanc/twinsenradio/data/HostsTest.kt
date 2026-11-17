package net.mspanc.twinsenradio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Presenters as they come from the guides - RNS's strings are real, 17.11.2026. */
class HostsTest {

    private val two = "Klaudiusz Szlezak, Weronika Wawrzkowicz"

    @Test
    fun oneNameStaysWholeInEveryFormat() {
        HostsFormat.entries.forEach {
            assertEquals("Marcin Łukawski", Hosts.format("Marcin Łukawski", it, 12_345))
        }
    }

    @Test
    fun initialsWithAndWithoutTheSpace() {
        assertEquals("K. Szlezak, W. Wawrzkowicz", Hosts.format(two, HostsFormat.INITIALS))
        assertEquals("K.Szlezak, W.Wawrzkowicz", Hosts.format(two, HostsFormat.INITIALS_TIGHT))
        assertEquals("W. Mann, M. Mann", Hosts.format("Wojciech Mann, Marcin Mann", HostsFormat.INITIALS))
    }

    @Test
    fun fourPresentersAndADoubleBarrelledName() {
        assertEquals(
            "J. Janczy, T. Ławnicki, P. Rabiega, D. Kwiek",
            Hosts.format("Jan Janczy, Tomasz Ławnicki, Patryk Rabiega, Damian Kwiek", HostsFormat.INITIALS)
        )
        assertEquals(
            "A. Lipka-Barnett, J. Niebudek",
            Hosts.format("Agnieszka Lipka-Barnett, Jan Niebudek", HostsFormat.INITIALS)
        )
    }

    @Test
    fun whatIsNotAPersonIsLeftAlone() {
        assertEquals(
            "Donny Hathaway Live (1972), M. Kydryński",
            Hosts.format("Donny Hathaway Live (1972), Marcin Kydryński", HostsFormat.INITIALS)
        )
        assertEquals(
            "Dominika Czajkowska Quartet",
            Hosts.format("Dominika Czajkowska Quartet", HostsFormat.INITIALS)
        )
    }

    @Test
    fun rotationShowsOneAtATimeWithTheCommaOnAllButTheLast() {
        assertEquals("Klaudiusz Szlezak,", Hosts.format(two, HostsFormat.ROTATE, 0))
        assertEquals("Klaudiusz Szlezak,", Hosts.format(two, HostsFormat.ROTATE, 1_999))
        assertEquals("Weronika Wawrzkowicz", Hosts.format(two, HostsFormat.ROTATE, 2_000))
        assertEquals("Klaudiusz Szlezak,", Hosts.format(two, HostsFormat.ROTATE, 4_000))
    }

    @Test
    fun rotationFollowsTheChosenStep() {
        assertEquals("Klaudiusz Szlezak,", Hosts.format(two, HostsFormat.ROTATE, 4_999, 5_000))
        assertEquals("Weronika Wawrzkowicz", Hosts.format(two, HostsFormat.ROTATE, 5_000, 5_000))
        assertEquals("Klaudiusz Szlezak,", Hosts.format(two, HostsFormat.ROTATE, 10_000, 5_000))
        // The next redraw lands just past the next mark of that step.
        assertEquals(1_020, Hosts.untilNextTurn(9_000, 5_000))
        assertEquals(5_020, Hosts.untilNextTurn(10_000, 5_000))
    }

    @Test
    fun onlyRotationWithSeveralNamesChangesWithTime() {
        assertTrue(Hosts.rotates(two, HostsFormat.ROTATE))
        assertFalse(Hosts.rotates("Marcin Łukawski", HostsFormat.ROTATE))
        assertFalse(Hosts.rotates(two, HostsFormat.INITIALS))
        assertFalse(Hosts.rotates("", HostsFormat.ROTATE))
    }

    @Test
    fun otherSeparators() {
        assertEquals(listOf("Wojciech Mann", "Krzysztof Materna"), Hosts.split("Wojciech Mann i Krzysztof Materna"))
        assertEquals(listOf("A B", "C D"), Hosts.split("A B & C D"))
        // "i" inside a word is not a separator
        assertEquals(listOf("Iwona Pavlović"), Hosts.split("Iwona Pavlović"))
    }
}
