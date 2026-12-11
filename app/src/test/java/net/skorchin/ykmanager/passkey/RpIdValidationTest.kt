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

    @Test
    fun lengthLimits() {
        val l63 = "a".repeat(63)
        val name253 = listOf(l63, l63, l63, "a".repeat(61)).joinToString(".")
        assertTrue(name253.length == 253)
        assertTrue(CallerVerifier.isValidRpId(name253))
        assertFalse(CallerVerifier.isValidRpId("a.$name253"))
        assertTrue(CallerVerifier.isValidRpId("$l63.com"))
    }

    @Test
    fun rejectsEmptyLabelsAndOddCharacters() {
        listOf(
            "example..com", "_dmarc.example.com", "example%2ecom", "example.com\n", "exa\tmple.com",
            "1.2.3.4", "10.0.0.1", "example.com,evil.com", "example.com;evil.com", "user:pass@example.com",
        ).forEach { assertFalse(it, CallerVerifier.isValidRpId(it)) }
    }

    @Test
    fun caseAndUnicodeNamesAreAccepted() {
        listOf("EXAMPLE.COM", "Login.Example.Com", "BÜCHER.example", "例え.jp").forEach { assertTrue(it, CallerVerifier.isValidRpId(it)) }
    }
}

