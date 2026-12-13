package net.skorchin.ykmanager.yubi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HsmAuthSessionTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Same vector as yubikey-manager's test_password_to_key. */
    @Test fun derivesYubiHsmKeysFromPassword() {
        val k = HsmAuthSession.deriveKeys("password".toCharArray())
        assertArrayEquals(hex("090b47dbed595654901dee1cc655e420"), k.copyOfRange(0, 16))
        assertArrayEquals(hex("592fd483f759e29909a04c4505d2ce0a"), k.copyOfRange(16, 32))
    }

    @Test fun passwordIsZeroPaddedTo16Bytes() {
        val p = HsmAuthSession.password("abc".toByteArray())
        assertEquals(16, p.size)
        assertArrayEquals("abc".toByteArray() + ByteArray(13), p)
        assertThrows(UserFacingException::class.java) { HsmAuthSession.password(ByteArray(17)) }
    }

    @Test fun labelLength() {
        assertThrows(UserFacingException::class.java) { HsmAuthSession.label("") }
        assertThrows(UserFacingException::class.java) { HsmAuthSession.label("x".repeat(65)) }
        assertEquals(64, HsmAuthSession.label("x".repeat(64)).size)
    }
}
