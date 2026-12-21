package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.core.smartcard.scp.Scp11KeyParams
import com.yubico.yubikit.core.smartcard.scp.ScpKeyParams
import com.yubico.yubikit.core.smartcard.scp.ScpKid
import com.yubico.yubikit.core.smartcard.scp.SecurityDomainSession

/**
 * Encrypted NFC (SCP11b) for smart card sessions: when to use it, and the key's SCP11b
 * parameters, cached per key. Kept out of [YubiKeyCore] so the decision and the cache are
 * plain code with unit tests (ScpChannelTest).
 *
 * Trust model: the key's SCP11b public key is read from its own Security Domain and taken from
 * the last (leaf) certificate of the bundle. The chain is NOT checked against a CA, the same as
 * `ykman --scp11b` without `--scp-ca`. That protects against passive NFC eavesdropping, but an
 * active relay that answers in the key's place could substitute its own certificate. See
 * docs/SECURITY-REVIEW.md, "Encrypted NFC (SCP11b)".
 */
class ScpChannel(
    private val enabled: () -> Boolean,
    private val keyInfo: () -> KeyInfo?,
    private val readParams: (SmartCardConnection) -> Scp11KeyParams = ::readFromSecurityDomain,
) {
    private val cache = ScpCache<Scp11KeyParams>()

    /** SCP11b parameters for [conn], or null when the channel stays plain. */
    fun paramsFor(conn: SmartCardConnection): ScpKeyParams? {
        val info = keyInfo()
        if (!wanted(enabled(), conn.transport, info?.version)) return null
        val serial = info?.serial
        cache.get(serial)?.let { return it }
        return try {
            readParams(conn).also { cache.put(serial, it) }
        } catch (e: UserFacingException) {
            throw e
        } catch (e: Exception) {
            throw UserFacingException(
                "Couldn't set up the encrypted NFC channel (${e.message}). Turn off \"Encrypt NFC traffic\" in Settings to continue."
            )
        }
    }

    companion object {
        /**
         * Use SCP11b only when the user turned it on, the key is on NFC (USB is a local cable,
         * so plain APDUs are kept) and the firmware is new enough (SCP11b needs 5.7.2+). Unknown firmware stays plain.
         */
        fun wanted(enabled: Boolean, transport: Transport, version: Version?): Boolean =
            enabled && transport == Transport.NFC &&
                version?.isAtLeast(5, 7, 2) == true

        /** Read the SCP11b key reference and the leaf certificate's public key from the key. */
        fun readFromSecurityDomain(conn: SmartCardConnection): Scp11KeyParams {
            val sd = SecurityDomainSession(conn)
            val ref = sd.keyInformation.keys.firstOrNull { it.kid == ScpKid.SCP11b }
                ?: throw UserFacingException("This key has no SCP11b key. Turn off \"Encrypt NFC traffic\" in Settings.")
            val certs = sd.getCertificateBundle(ref)
            val leaf = leaf(certs)
                ?: throw UserFacingException("The key's SCP11b certificate is missing. Turn off \"Encrypt NFC traffic\" in Settings.")
            return Scp11KeyParams(ref, leaf.publicKey)
        }

        /** The Security Domain returns the bundle CA-first, so the key's own certificate is last. */
        fun <T> leaf(chain: List<T>): T? = chain.lastOrNull()
    }
}

/**
 * Remembers SCP11b parameters for the key they were read from. A key that reports no serial
 * number is never cached: two such keys would otherwise share the first key's parameters, and
 * the second key's encrypted session would fail to open.
 */
class ScpCache<T : Any> {
    private var entry: Pair<Int, T>? = null

    fun get(serial: Int?): T? {
        if (serial == null) return null
        return entry?.takeIf { it.first == serial }?.second
    }

    fun put(serial: Int?, value: T) {
        entry = if (serial == null) null else serial to value
    }

    fun clear() { entry = null }
}
