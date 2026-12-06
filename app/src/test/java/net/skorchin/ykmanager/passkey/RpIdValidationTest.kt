package net.skorchin.ykmanager.passkey

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RpIdValidationTest {

    @Test
    fun acceptsPlainDomains() {
        listOf("example.com", "login.example.co.uk", "xn--bcher-kva.example", "bücher.example", "a-b.example.com", "GitHub.com")
            .forEach { assertTrue(it, CallerVerifier.isValidRpId(it)) }
    }

    @Test
    fun rejectsUrlTricksAndOddNames() {
        listOf(
            "example.com@evil.com", "example.com/evil", "example.com:443", "example.com?x", "example.com#x",
            "evil.com\\\\example.com", "example.com.", ".example.com", "-bad.example.com", "bad-.example.com",
            "exa mple.com", " example.com", "192.168.1.1", "[::1]", "", "a".repeat(64) + ".com",
            "localhost",
        ).forEach { assertFalse(it, CallerVerifier.isValidRpId(it)) }
    }

    @Test
    fun singleLabelOnlyForBrowsers() {
        assertTrue(CallerVerifier.isValidRpId("localhost", allowSingleLabel = true))
        assertFalse(CallerVerifier.isValidRpId("localhost", allowSingleLabel = false))
    }
}
