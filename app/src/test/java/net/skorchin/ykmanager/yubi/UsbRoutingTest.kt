package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.application.ApplicationNotAvailableException
import com.yubico.yubikit.core.application.CommandException
import net.skorchin.ykmanager.yubi.UsbRouting.Outcome
import net.skorchin.ykmanager.yubi.UsbRouting.Rescan
import net.skorchin.ykmanager.yubi.UsbRouting.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UsbRoutingTest {

    // --- USB first, NFC fallback -------------------------------------------------------------

    @Test fun keyHandedOverRunsOnUsb() {
        assertEquals(Route.USB, UsbRouting.route(usbHandedOver = true, yubicoAttached = true))
        assertEquals(Route.USB, UsbRouting.route(usbHandedOver = true, yubicoAttached = false))
    }

    @Test fun pluggedInButNotHandedOverReconnects() {
        assertEquals(Route.RECONNECT, UsbRouting.route(usbHandedOver = false, yubicoAttached = true))
    }

    @Test fun noKeyOnUsbUsesNfc() {
        assertEquals(Route.NFC, UsbRouting.route(usbHandedOver = false, yubicoAttached = false))
    }

    @Test fun refusalsStayOnUsbButTransportErrorsFallBack() {
        assertEquals(Outcome.REFUSED, UsbRouting.classify(UserFacingException("Wrong PIN")))
        assertEquals(Outcome.REFUSED, UsbRouting.classify(object : CommandException("refused") {}))
        assertEquals(Outcome.TRANSPORT_FAILED, UsbRouting.classify(ApplicationNotAvailableException("off on USB")))
        assertEquals(Outcome.TRANSPORT_FAILED, UsbRouting.classify(IOException("pipe closed")))
        assertEquals(Outcome.TRANSPORT_FAILED, UsbRouting.classify(IllegalStateException()))
    }

    @Test fun connectFailureReasonFollowsAndroidAccess() {
        assertEquals("USB access for FobHelm was not granted", UsbRouting.connectFailureReason(false))
        assertEquals("the key was unplugged", UsbRouting.connectFailureReason(null))
        assertEquals("the key did not respond on USB", UsbRouting.connectFailureReason(true))
    }

    // --- Lock-screen USB drops ---------------------------------------------------------------

    private val fmt: (Long) -> String = { "T$it" }

    @Test fun noDropNoNote() = assertNull(UsbRouting.dropReason(null, 1_000, fmt))

    @Test fun recentDropExplainsLockScreen() {
        val note = UsbRouting.dropReason(droppedAt = 1_000, now = 1_000 + 5 * 60_000L, formatTime = fmt)!!
        assertTrue(note.startsWith("Android disconnected the key from USB at T1000"))
        assertTrue(note.contains("screen locks"))
        assertTrue(note.contains("plug it back in"))
    }

    @Test fun dropNoteExpiresAfterAnHour() {
        val window = UsbRouting.DROP_NOTE_WINDOW_MS
        assertTrue(UsbRouting.dropReason(0, window, fmt) != null)
        assertNull(UsbRouting.dropReason(0, window + 1, fmt))
    }

    // --- Switching keys ----------------------------------------------------------------------

    @Test fun differentSerialIsASwitch() = assertTrue(UsbRouting.isKeySwitch(1111, 2222))

    @Test fun sameSerialIsNotASwitch() = assertFalse(UsbRouting.isKeySwitch(1111, 1111))

    @Test fun firstKeyOrKeysWithoutSerialAreNotASwitch() {
        assertFalse(UsbRouting.isKeySwitch(null, 2222))
        assertFalse(UsbRouting.isKeySwitch(1111, null))
        assertFalse(UsbRouting.isKeySwitch(null, null))
    }

    // --- Rescan when the main screen comes to the front --------------------------------------

    private fun rescan(
        passkey: Boolean = false, access: Boolean = true, running: Boolean = true,
        handed: Boolean = true, read: Boolean = false, busy: Boolean = false, reread: Boolean = false,
    ) = UsbRouting.rescan(passkey, access, running, handed, read, busy, reread)

    @Test fun passkeyPromptOwnsTheKey() = assertEquals(Rescan.NOTHING, rescan(passkey = true))

    @Test fun noAccessLeavesItToYubiKit() = assertEquals(Rescan.NOTHING, rescan(access = false, running = false))

    @Test fun startsDiscoveryWhenStopped() = assertEquals(Rescan.START_DISCOVERY, rescan(running = false))

    @Test fun restartsDiscoveryWhenKeyNotHandedOver() = assertEquals(Rescan.RESTART_DISCOVERY, rescan(handed = false))

    @Test fun readsAnUnreadKeyOnce() {
        assertEquals(Rescan.READ_KEY, rescan())
        assertEquals(Rescan.NOTHING, rescan(reread = true))
        assertEquals(Rescan.NOTHING, rescan(busy = true))
        assertEquals(Rescan.NOTHING, rescan(read = true))
    }

    // --- Errors ------------------------------------------------------------------------------

    @Test fun hidTransportErrorFoundInCauseChain() {
        assertTrue(UsbRouting.isHidTransportError(IOException("wrap", IOException("Unexpected amount of data read: -1"))))
        assertFalse(UsbRouting.isHidTransportError(IOException("Timed out")))
    }

    @Test fun describePrefersOwnMessageThenRootCauseThenClassName() {
        assertEquals("outer", UsbRouting.describe(IOException("outer", IOException("inner"))))
        assertEquals("inner", UsbRouting.describe(RuntimeException(null as String?, IOException("inner"))))
        assertEquals("IllegalStateException", UsbRouting.describe(IllegalStateException()))
        assertEquals(UsbRouting.describe(IOException("x")), YubiKeyCore.describe(IOException("x")))
    }

    // --- USB event log -----------------------------------------------------------------------

    @Test fun eventLogKeepsTheNewestEntriesWithTimestamps() {
        var n = 0
        val log = UsbEventLog(capacity = 3) { "t${n++}" }
        listOf("a", "b", "c", "d").forEach(log::add)
        assertEquals(listOf("t1  b", "t2  c", "t3  d"), log.snapshot())
    }
}
