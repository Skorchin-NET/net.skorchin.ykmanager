package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.core.smartcard.scp.KeyRef
import com.yubico.yubikit.core.smartcard.scp.Scp11KeyParams
import com.yubico.yubikit.core.smartcard.scp.ScpKid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.Proxy
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

class ScpChannelTest {

    private val v572 = Version(5, 7, 2)

    // --- When to encrypt ----------------------------------------------------------------------

    @Test fun onlyOverNfcWithTheSettingOnAndNewEnoughFirmware() {
        assertTrue(ScpChannel.wanted(enabled = true, transport = Transport.NFC, version = v572))
        assertTrue(ScpChannel.wanted(true, Transport.NFC, Version(5, 8, 0)))
        assertFalse("setting off", ScpChannel.wanted(false, Transport.NFC, v572))
        assertFalse("USB stays plain", ScpChannel.wanted(true, Transport.USB, v572))
        assertFalse("5.7.1 has no SCP11b", ScpChannel.wanted(true, Transport.NFC, Version(5, 7, 1)))
        assertFalse("5.4 has no SCP11b", ScpChannel.wanted(true, Transport.NFC, Version(5, 4, 3)))
        assertFalse("unknown firmware stays plain", ScpChannel.wanted(true, Transport.NFC, null))
    }

    @Test fun leafCertificateIsLastInTheBundle() {
        assertEquals("leaf", ScpChannel.leaf(listOf("ca", "intermediate", "leaf")))
        assertEquals("only", ScpChannel.leaf(listOf("only")))
        assertNull(ScpChannel.leaf(emptyList<String>()))
    }

    // --- Cache ----------------------------------------------------------------------------------

    @Test fun cacheIsPerSerial() {
        val c = ScpCache<String>()
        c.put(1111, "a")
        assertEquals("a", c.get(1111))
        assertNull(c.get(2222))
        c.put(2222, "b")
        assertNull("only the latest key is kept", c.get(1111))
        assertEquals("b", c.get(2222))
        c.clear()
        assertNull(c.get(2222))
    }

    @Test fun keysWithoutASerialAreNeverCached() {
        val c = ScpCache<String>()
        c.put(null, "first key")
        assertNull("a second serial-less key must not get the first key's parameters", c.get(null))
        c.put(1111, "a")
        c.put(null, "x")
        assertNull("caching a serial-less key also drops the previous entry", c.get(1111))
    }

    // --- paramsFor -----------------------------------------------------------------------------

    private fun conn(t: Transport): SmartCardConnection =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SmartCardConnection::class.java)) { _, m, _ ->
            when (m.name) {
                "getTransport" -> t
                "isExtendedLengthApduSupported" -> false
                "close" -> null
                else -> throw UnsupportedOperationException(m.name)
            }
        } as SmartCardConnection

    private fun params(): Scp11KeyParams {
        val kpg = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        return Scp11KeyParams(KeyRef(ScpKid.SCP11b, 0x01), kpg.generateKeyPair().public)
    }

    private fun key(serial: Int?, version: Version = v572) =
        KeyInfo(Transport.NFC, deviceInfo = null, otpState = null, otpVersion = version, serial = serial)

    @Test fun plainChannelDoesNotTouchTheKey() {
        var reads = 0
        val ch = ScpChannel(enabled = { false }, keyInfo = { key(1111) }, readParams = { reads++; params() })
        assertNull(ch.paramsFor(conn(Transport.NFC)))
        val on = ScpChannel(enabled = { true }, keyInfo = { key(1111) }, readParams = { reads++; params() })
        assertNull(on.paramsFor(conn(Transport.USB)))
        assertEquals(0, reads)
    }

    @Test fun readsOncePerKeyAndRereadsForAnotherKey() {
        var reads = 0
        var current = key(1111)
        val ch = ScpChannel(enabled = { true }, keyInfo = { current }, readParams = { reads++; params() })
        val first = ch.paramsFor(conn(Transport.NFC))
        assertSame(first, ch.paramsFor(conn(Transport.NFC)))
        assertEquals(1, reads)
        current = key(2222)
        ch.paramsFor(conn(Transport.NFC))
        assertEquals(2, reads)
    }

    @Test fun serialLessKeyIsReadOnEveryConnection() {
        var reads = 0
        val ch = ScpChannel(enabled = { true }, keyInfo = { key(null) }, readParams = { reads++; params() })
        ch.paramsFor(conn(Transport.NFC)); ch.paramsFor(conn(Transport.NFC))
        assertEquals(2, reads)
    }

    @Test fun failuresTellTheUserHowToContinue() {
        val ch = ScpChannel(enabled = { true }, keyInfo = { key(1111) }, readParams = { throw java.io.IOException("tag lost") })
        try { ch.paramsFor(conn(Transport.NFC)); fail() } catch (e: UserFacingException) {
            assertTrue(e.message!!.contains("tag lost"))
            assertTrue(e.message!!.contains("Encrypt NFC traffic"))
        }
        val own = ScpChannel(enabled = { true }, keyInfo = { key(1111) },
            readParams = { throw UserFacingException("This key has no SCP11b key.") })
        try { own.paramsFor(conn(Transport.NFC)); fail() } catch (e: UserFacingException) {
            assertEquals("This key has no SCP11b key.", e.message)
        }
    }
}
