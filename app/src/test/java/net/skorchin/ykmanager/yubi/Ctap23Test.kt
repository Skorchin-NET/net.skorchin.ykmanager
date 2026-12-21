package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.fido.ctap.Ctap2Session
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ctap23Test {

    /** Build InfoData the way YubiKit does from a decoded getInfo response (fromData is private). */
    private fun info(extra: Map<Int, Any> = emptyMap()): Ctap2Session.InfoData {
        val data = mutableMapOf<Int, Any>(
            1 to listOf("FIDO_2_0", "FIDO_2_1", "FIDO_2_3"),
            3 to ByteArray(16),
            4 to mapOf("rk" to true, "clientPin" to true),
            6 to listOf(2, 1),
        )
        data.putAll(extra)
        val m = Ctap2Session.InfoData::class.java.getDeclaredMethod("fromData", Map::class.java)
        m.isAccessible = true
        return m.invoke(null, data) as Ctap2Session.InfoData
    }

    // --- getInfo fields ------------------------------------------------------------------------

    @Test fun olderKeyReportsNothingNew() {
        val c = Ctap23Info.from(info())
        assertFalse(c.any)
        assertNull(c.pinComplexityPolicy)
        assertNull(c.pinComplexityPolicyUrl)
        assertNull(c.uvCountSinceLastPinEntry)
        assertTrue(c.transportsForReset.isEmpty())
        assertTrue(c.attestationFormats.isEmpty())
        assertFalse(c.hasEncIdentifier)
        assertFalse(c.hasEncCredStoreState)
    }

    @Test fun firmware58FieldsAreRead() {
        val c = Ctap23Info.from(info(mapOf(
            22 to listOf("packed", "none"),
            23 to 2,
            24 to true,
            26 to listOf("usb"),
            27 to true,
            28 to "https://example.com/pin-policy".toByteArray(),
            29 to 32,
        )))
        assertTrue(c.any)
        assertEquals(32, c.maxPinLength)
        assertEquals(true, c.pinComplexityPolicy)
        assertEquals("https://example.com/pin-policy", c.pinComplexityPolicyUrl)
        assertTrue(c.longTouchForReset)
        assertEquals(listOf("usb"), c.transportsForReset)
        assertEquals(listOf("packed", "none"), c.attestationFormats)
        assertEquals(2, c.uvCountSinceLastPinEntry)
    }

    @Test fun defaultMaxPinLengthIsNotShownAsReported() {
        // YubiKit reports 63 when the key sends nothing; older keys must not show a CTAP 2.3 row.
        assertNull(Ctap23Info.from(info()).maxPinLength)
        assertNull(Ctap23Info.from(info(mapOf(29 to 63))).maxPinLength)
        assertEquals(48, Ctap23Info.from(info(mapOf(29 to 48))).maxPinLength)
    }

    @Test fun blankPolicyUrlIsIgnored() {
        assertNull(Ctap23Info.from(info(mapOf(28 to "  ".toByteArray()))).pinComplexityPolicyUrl)
    }

    @Test fun encryptedIdentifierAndCredStoreStateAreDetected() {
        val blob = ByteArray(32) { it.toByte() } // IV (16) + one AES block, as the key sends them
        val c = Ctap23Info.from(info(mapOf(25 to blob, 30 to blob)))
        assertTrue(c.hasEncIdentifier)
        assertTrue("encCredStoreState present must be reported", c.hasEncCredStoreState)
        assertTrue(c.any)
    }

    // --- Read-only passkey-list tokens ---------------------------------------------------------

    private class MapStore : ReadOnlyTokens.Store {
        val m = linkedMapOf<String, ByteArray>()
        override fun names() = m.keys.toSet()
        override fun get(deviceId: String) = m[deviceId]
        override fun put(deviceId: String, key: ByteArray) { m[deviceId] = key }
        override fun remove(deviceId: String) { m.remove(deviceId) }
        override fun clear() = m.clear()
    }

    private val idA = byteArrayOf(0x0a, 0x0b)
    private val idB = byteArrayOf(0x0c)
    private val tokA = byteArrayOf(1, 2, 3)
    private val tokB = byteArrayOf(4, 5, 6)

    /** Stands in for InfoData.getIdentifier: only the key's own token decrypts its identifier. */
    private fun keyIdentifies(id: ByteArray, token: ByteArray): (ByteArray) -> ByteArray? =
        { t -> if (t.contentEquals(token)) id else byteArrayOf(0x7f) }

    @Test fun storedTokenIsFoundForItsKeyWithItsProtocol() {
        val s = MapStore(); val t = ReadOnlyTokens(s)
        t.store(idA, 2, tokA)
        t.store(idB, 1, tokB)
        assertEquals(setOf("0a0b", "0c"), s.names())
        val a = t.find(keyIdentifies(idA, tokA))!!
        assertEquals("0a0b", a.name); assertEquals(2, a.protocolVersion); assertArrayEquals(tokA, a.token)
        val b = t.find(keyIdentifies(idB, tokB))!!
        assertEquals(1, b.protocolVersion); assertArrayEquals(tokB, b.token)
    }

    @Test fun anotherKeyGetsNoToken() {
        val t = ReadOnlyTokens(MapStore())
        t.store(idA, 2, tokA)
        assertNull(t.find(keyIdentifies(byteArrayOf(0x55), byteArrayOf(9))))
        assertNull("decrypt failures are skipped", t.find { throw java.security.GeneralSecurityException("bad") })
        assertNull("a key with no identifier", t.find { null })
    }

    @Test fun damagedEntriesAreSkipped() {
        val s = MapStore(); val t = ReadOnlyTokens(s)
        s.put("0a0b", byteArrayOf(2)) // version only, no token
        assertNull(t.find(keyIdentifies(idA, tokA)))
        assertNull(ReadOnlyTokens.decode(ByteArray(0)))
        assertEquals(2, ReadOnlyTokens.decode(ReadOnlyTokens.encode(2, tokA))!!.first)
    }

    @Test fun forgetOneOrAll() {
        val s = MapStore(); val t = ReadOnlyTokens(s)
        t.store(idA, 2, tokA); t.store(idB, 2, tokB)
        t.forget("0a0b")
        assertEquals(setOf("0c"), s.names())
        t.store(idA, 2, tokA)
        t.forget(null)
        assertTrue(s.names().isEmpty())
    }
}
