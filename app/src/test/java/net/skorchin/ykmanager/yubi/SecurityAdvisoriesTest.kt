package net.skorchin.ykmanager.yubi

import net.skorchin.ykmanager.yubi.SecurityAdvisories.KeyFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAdvisoriesTest {
    private fun ids(f: KeyFacts) = SecurityAdvisories.forFacts(f).map { it.id }.toSet()

    @Test fun current5xFirmwareHasNoAdvisories() {
        assertEquals(emptySet<String>(), ids(KeyFacts(5, 7, 4)))
        assertEquals(emptySet<String>(), ids(KeyFacts(5, 8, 0)))
        assertEquals(emptySet<String>(), ids(KeyFacts(5, 7, 4, isBio = true)))
    }

    @Test fun firmware570To573OnlyHasPinProtocolIssue() {
        assertEquals(setOf("YSA-2025-02"), ids(KeyFacts(5, 7, 0)))
        assertEquals(setOf("YSA-2025-02"), ids(KeyFacts(5, 7, 3, isSecurityKey = true)))
    }

    @Test fun eucleakBoundaries() {
        assertTrue("YSA-2024-03" in ids(KeyFacts(5, 6, 9)))
        assertTrue("YSA-2024-03" !in ids(KeyFacts(5, 7, 0)))
        // Bio is fixed later, in 5.7.2.
        assertTrue("YSA-2024-03" in ids(KeyFacts(5, 7, 1, isBio = true)))
        assertTrue("YSA-2024-03" !in ids(KeyFacts(5, 7, 2, isBio = true)))
        // Not listed for YubiKey 4.
        assertTrue("YSA-2024-03" !in ids(KeyFacts(4, 3, 7)))
    }

    @Test fun commonOlderFiveSeriesKey() {
        assertEquals(setOf("YSA-2024-03", "YSA-2025-02", "YSA-2024-02"), ids(KeyFacts(5, 4, 3)))
        assertEquals(setOf("YSA-2024-03", "YSA-2024-02"), ids(KeyFacts(5, 4, 0)))
        assertEquals(setOf("YSA-2024-03", "YSA-2025-02"), ids(KeyFacts(5, 6, 3)))
    }

    @Test fun rpEnumerationOnBio() {
        assertTrue("YSA-2024-02" in ids(KeyFacts(5, 6, 3, isBio = true)))
        assertTrue("YSA-2024-02" !in ids(KeyFacts(5, 6, 4, isBio = true)))
    }

    @Test fun ndefAccessCodeOnlyOnFiveNfc() {
        assertTrue("YSA-2020-04" in ids(KeyFacts(5, 2, 6, isFiveNfc = true)))
        assertTrue("YSA-2020-04" in ids(KeyFacts(5, 3, 1, isFiveNfc = true)))
        assertTrue("YSA-2020-04" !in ids(KeyFacts(5, 2, 7, isFiveNfc = true)))
        assertTrue("YSA-2020-04" !in ids(KeyFacts(5, 3, 2, isFiveNfc = true)))
        assertTrue("YSA-2020-04" !in ids(KeyFacts(5, 2, 4)))
        assertTrue("YSA-2020-04" !in ids(KeyFacts(5, 2, 4, isFiveNfc = true, isFips = true)))
    }

    @Test fun olderGenerations() {
        assertEquals(setOf("YSA-2017-01"), ids(KeyFacts(4, 3, 4)))
        assertEquals(emptySet<String>(), ids(KeyFacts(4, 3, 5)))
        assertEquals(emptySet<String>(), ids(KeyFacts(4, 2, 5)))
        assertEquals(setOf("YSA-2019-02"), ids(KeyFacts(4, 4, 4, isFips = true)))
        assertEquals(emptySet<String>(), ids(KeyFacts(4, 4, 5, isFips = true)))
        assertEquals(setOf("YSA-2018-01"), ids(KeyFacts(3, 4, 9)))
        assertEquals(emptySet<String>(), ids(KeyFacts(3, 5, 0)))
    }

    @Test fun moderateSortsFirst() {
        assertEquals("YSA-2024-03", SecurityAdvisories.forFacts(KeyFacts(5, 4, 3)).first().id)
    }

    @Test fun everyAdvisoryLinksToYubico() {
        SecurityAdvisories.all.forEach {
            assertTrue(it.url.startsWith("https://www.yubico.com/support/security-advisories/"))
        }
    }
}
