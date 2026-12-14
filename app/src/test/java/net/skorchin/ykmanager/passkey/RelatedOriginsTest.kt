package net.skorchin.ykmanager.passkey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Related Origin Requests: Meta registers passkeys for accounts.meta.com from facebook.com pages. */
class RelatedOriginsTest {

    // Shape of https://accounts.meta.com/.well-known/webauthn (Dec 2026), shortened.
    private val meta = """{"origins":["https://messenger.com","https://www.messenger.com","https://facebook.com",
        "https://www.facebook.com","https://m.facebook.com","https://accountscenter.facebook.com",
        "https://instagram.com","https://accountscenter.instagram.com","https://accounts.meta.com",
        "https://muse.ai","https://de-de.facebook.com","https://evil.example"]}"""

    @Test fun listedOriginIsAllowed() {
        assertTrue(CallerVerifier.relatedOriginListed(meta, "https://accountscenter.facebook.com"))
        assertTrue(CallerVerifier.relatedOriginListed(meta, "https://m.facebook.com/"))
        assertTrue(CallerVerifier.relatedOriginListed(meta, "https://muse.ai"))
        assertTrue(CallerVerifier.relatedOriginListed(meta, "https://de-de.facebook.com"))
    }

    @Test fun unlistedOrDifferentSchemeOrPortIsRefused() {
        assertFalse(CallerVerifier.relatedOriginListed(meta, "https://web.facebook.com"))
        assertFalse(CallerVerifier.relatedOriginListed(meta, "http://www.facebook.com"))
        assertFalse(CallerVerifier.relatedOriginListed(meta, "https://www.facebook.com:8443"))
        assertFalse(CallerVerifier.relatedOriginListed(meta, "https://facebook.com.evil.example"))
    }

    @Test fun onlyFirstFiveSiteLabelsCount() {
        // messenger, facebook, instagram, meta, muse are the five labels; a sixth is ignored.
        assertFalse(CallerVerifier.relatedOriginListed(meta, "https://evil.example"))
    }

    @Test fun malformedDocumentGrantsNothing() {
        assertFalse(CallerVerifier.relatedOriginListed("not json", "https://www.facebook.com"))
        assertFalse(CallerVerifier.relatedOriginListed("""{"origins":"https://www.facebook.com"}""", "https://www.facebook.com"))
    }

    @Test fun siteLabels() {
        assertEquals("facebook", CallerVerifier.siteLabel("accountscenter.facebook.com"))
        assertEquals("example", CallerVerifier.siteLabel("www.example.co.uk"))
        assertEquals("muse", CallerVerifier.siteLabel("muse.ai"))
    }
}

class PasskeyLogRedactionTest {
    @Test fun prfOutputsAreNotLogged() {
        val ext = org.json.JSONObject("""{"prf":{"enabled":true,"results":{"first":"HwBMjBr8gdTSCqnn-iSNdsDsT98TV2pCV1xRz7Koj7A"}},"credProps":{"rk":true}}""")
        val s = PasskeyDiagnostics.redactExtensions(ext).toString()
        assertFalse(s.contains("HwBMjBr8"))
        assertTrue(s.contains("\"enabled\":true"))
        assertTrue(s.contains("\"rk\":true"))
    }
}

class TransportFilterTest {
    @Test fun smartCardIsDropped() {
        val out = PasskeyJson.compatibleTransports(org.json.JSONArray(listOf("nfc", "smart-card", "usb")))
        assertEquals("[\"nfc\",\"usb\"]", out.toString())
    }
}
