package net.skorchin.ykmanager.yubi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DiagLogTest {
    @Test fun redactsOtpauthLinksAndSecrets() {
        val s = DiagLog.redact("bad uri otpauth://totp/GitHub:me?secret=JBSWY3DPEHPK3PXP&issuer=GitHub here")
        assertFalse(s.contains("JBSWY3DPEHPK3PXP"))
        assertFalse(s.contains("GitHub:me"))
        assertEquals("bad uri otpauth://[redacted] here", s)
    }

    @Test fun redactsMigrationExportsAndBareParams() {
        assertEquals("x otpauth-migration://[redacted]", DiagLog.redact("x otpauth-migration://offline?data=CjEKCkhlbGxv"))
        assertEquals("secret=[redacted]&period=30", DiagLog.redact("secret=ABC&period=30"))
    }

    @Test fun describesWithoutContents() {
        assertEquals("nothing", DiagLog.describe(null))
        assertEquals("44 characters, otpauth://", DiagLog.describe("otpauth://totp/a?secret=ABCDEFGHIJKLMNOPQRST"))
        assertEquals("5 characters, not a link", DiagLog.describe("hello"))
    }
}
