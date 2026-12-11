package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.YubiKeyType
import com.yubico.yubikit.management.Capability
import com.yubico.yubikit.management.DeviceInfo
import com.yubico.yubikit.management.FormFactor
import com.yubico.yubikit.yubiotp.ConfigurationState
import java.io.Closeable

// Types shared by YubiKeyCore and every feature (moved out of YubiKeyCore.kt unchanged).

/** How the app is currently talking to a YubiKey. */
enum class Link { NONE, USB, NFC }

/** Snapshot of the basic information every screen needs. */
data class KeyInfo(
    val transport: Transport,
    val deviceInfo: DeviceInfo?,
    val otpState: ConfigurationState?,
    val otpVersion: com.yubico.yubikit.core.Version?,
    val serial: Int?,
    /** Product name such as "YubiKey 5C NFC", "YubiKey NEO" or "Security Key NFC". */
    val name: String = "YubiKey",
    val keyType: YubiKeyType? = null,
) {
    val version: com.yubico.yubikit.core.Version? get() = deviceInfo?.version ?: otpVersion

    /** Capabilities the key supports over the transport it is currently connected on. */
    val supportedCapabilities: Int?
        get() = deviceInfo?.let { d ->
            val cur = d.getSupportedCapabilities(transport)
            // Some legacy keys only report one transport; fall back to the other.
            if (cur != 0) cur else d.getSupportedCapabilities(if (transport == Transport.USB) Transport.NFC else Transport.USB)
        }

    /** True if the key is known to support [cap]; unknown keys are treated as supporting everything. */
    fun supports(cap: Capability): Boolean {
        val caps = supportedCapabilities ?: return true
        return caps and cap.bit != 0
    }

    val isBio: Boolean
        get() = deviceInfo?.let {
            it.formFactor == FormFactor.USB_A_BIO || it.formFactor == FormFactor.USB_C_BIO || it.fpsVersion != null
        } ?: false

    /** FIDO-only products: Security Key series and YubiKey Bio FIDO Edition. */
    val isFidoOnly: Boolean
        get() = supportedCapabilities?.let { caps ->
            caps and (Capability.OTP.bit or Capability.OATH.bit or Capability.PIV.bit or
                Capability.OPENPGP.bit or Capability.HSMAUTH.bit) == 0
        } ?: false

    /** YubiKey 5.0+ style device configuration (per-application toggles, NFC, lock code). */
    val hasDeviceConfig: Boolean get() = version?.isAtLeast(5, 0, 0) ?: false

    /** YubiKey NEO / YubiKey 4 style USB interface mode switching. */
    val hasLegacyMode: Boolean
        get() = version?.let { it.isAtLeast(3, 0, 0) && it.isLessThan(5, 0, 0) } ?: false

    /** Device-wide reset exists on YubiKey Bio Multi-protocol Edition (firmware 5.6+). */
    val hasDeviceReset: Boolean
        get() = isBio && !isFidoOnly && (version?.isAtLeast(5, 6, 0) ?: false)
}

data class Message(val text: String, val isError: Boolean = false, val id: Long = System.nanoTime())

/** A dialog with a title, a body and optionally a value to copy. */
data class InfoDialog(val title: String, val body: String, val copyValue: String? = null)

/** A file the UI should offer to save (certificates, CSRs, ...). */
data class ExportFile(val suggestedName: String, val mimeType: String, val bytes: ByteArray)

typealias DeviceAction = suspend (YubiKeyDevice) -> Unit

/** An exception whose message is meant to be shown to the user as-is. */
class UserFacingException(message: String) : Exception(message)

internal inline fun <S : Closeable, T> S.useSession(block: (S) -> T): T {
    try {
        return block(this)
    } finally {
        try { close() } catch (_: Exception) { }
    }
}
