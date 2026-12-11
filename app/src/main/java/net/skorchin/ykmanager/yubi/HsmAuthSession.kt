package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.smartcard.Apdu
import com.yubico.yubikit.core.smartcard.ApduException
import com.yubico.yubikit.core.smartcard.AppId
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.core.smartcard.SmartCardProtocol
import com.yubico.yubikit.core.smartcard.scp.ScpKeyParams
import com.yubico.yubikit.core.util.Tlv
import com.yubico.yubikit.core.util.Tlvs
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The YubiHSM Auth application (firmware 5.4.3+): credentials that log in to a YubiHSM 2.
 *
 * YubiKit for Android has no YubiHSM Auth module, so this follows Yubico's own implementation
 * in yubikey-manager (`crates/yubikit/src/hsmauth.rs`), command for command.
 */
class HsmAuthSession(connection: SmartCardConnection, scp: ScpKeyParams? = null) {

    enum class Algorithm(val value: Int, val label: String) {
        AES128(38, "AES-128 (symmetric)"),
        EC_P256(39, "EC P-256 (asymmetric)");

        companion object { fun of(v: Int) = entries.firstOrNull { it.value == v } }
    }

    data class Credential(val label: String, val algorithm: Algorithm?, val retries: Int, val touchRequired: Boolean)

    /** A wrong management key or credential password; the key counts down tries. */
    class WrongSecret(val retriesLeft: Int) : Exception("Wrong password or key, $retriesLeft tries left")

    private val protocol = SmartCardProtocol(connection)
    val version: Version

    init {
        val select = protocol.select(AppId.HSMAUTH)
        if (scp != null) protocol.initScp(scp)
        val v = Tlvs.decodeMap(select)[TAG_VERSION]
        version = if (v != null && v.size >= 3) Version.fromBytes(v) else Version(0, 0, 0)
        protocol.configure(version)
    }

    val supportsAsymmetric get() = version.isAtLeast(5, 6, 0)
    val supportsChangePassword get() = version.isAtLeast(5, 8, 0)

    private fun send(ins: Int, data: ByteArray = ByteArray(0), p1: Int = 0, p2: Int = 0): ByteArray = try {
        protocol.sendAndReceive(Apdu(0, ins, p1, p2, data))
    } catch (e: ApduException) {
        val sw = e.sw.toInt() and 0xffff
        if (sw and 0xfff0 == 0x63c0) throw WrongSecret(sw and 0x0f)
        throw e
    }

    fun listCredentials(): List<Credential> =
        Tlvs.decodeList(send(INS_LIST)).filter { it.tag == TAG_LABEL_LIST && it.value.size >= 3 }.map {
            val v = it.value
            Credential(
                label = String(v, 2, v.size - 3, Charsets.UTF_8),
                algorithm = Algorithm.of(v[0].toInt() and 0xff),
                retries = v.last().toInt() and 0xff,
                touchRequired = v[1].toInt() != 0,
            )
        }

    fun managementKeyRetries(): Int = send(INS_GET_MANAGEMENT_KEY_RETRIES).fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }

    /** Store an AES-128 credential from its encryption and MAC keys. */
    fun putSymmetric(mgmtKey: ByteArray, label: String, keyEnc: ByteArray, keyMac: ByteArray, password: ByteArray, touch: Boolean) {
        require(keyEnc.size == 16 && keyMac.size == 16) { "Encryption and MAC keys must be 16 bytes each" }
        put(mgmtKey, label, Algorithm.AES128, listOf(Tlv(TAG_KEY_ENC, keyEnc), Tlv(TAG_KEY_MAC, keyMac)), password, touch)
    }

    /** Store an AES-128 credential derived from a password, as `ykman hsmauth credentials derive` does. */
    fun putDerived(mgmtKey: ByteArray, label: String, derivationPassword: CharArray, password: ByteArray, touch: Boolean) {
        val k = deriveKeys(derivationPassword)
        try { putSymmetric(mgmtKey, label, k.copyOfRange(0, 16), k.copyOfRange(16, 32), password, touch) } finally { k.fill(0) }
    }

    /** Import an EC P-256 private key (32-byte scalar). Firmware 5.6+. */
    fun putAsymmetric(mgmtKey: ByteArray, label: String, privateScalar: ByteArray, password: ByteArray, touch: Boolean) {
        if (!supportsAsymmetric) throw UserFacingException("Asymmetric credentials need firmware 5.6 or newer")
        put(mgmtKey, label, Algorithm.EC_P256, listOf(Tlv(TAG_PRIVATE_KEY, privateScalar)), password, touch)
    }

    /** Generate an EC P-256 key on the YubiKey. Firmware 5.6+. */
    fun generateAsymmetric(mgmtKey: ByteArray, label: String, password: ByteArray, touch: Boolean) {
        if (!supportsAsymmetric) throw UserFacingException("Asymmetric credentials need firmware 5.6 or newer")
        put(mgmtKey, label, Algorithm.EC_P256, listOf(Tlv(TAG_PRIVATE_KEY, ByteArray(0))), password, touch)
    }

    private fun put(mgmtKey: ByteArray, label: String, alg: Algorithm, keyTlvs: List<Tlv>, password: ByteArray, touch: Boolean) {
        val tlvs = listOf(Tlv(TAG_MANAGEMENT_KEY, mgmtKey), Tlv(TAG_LABEL, label(label)), Tlv(TAG_ALGORITHM, byteArrayOf(alg.value.toByte()))) +
            keyTlvs + listOf(Tlv(TAG_CREDENTIAL_PASSWORD, password(password)), Tlv(TAG_TOUCH, byteArrayOf(if (touch) 1 else 0)))
        val data = Tlvs.encodeList(tlvs)
        try { send(INS_PUT, data) } finally { data.fill(0) }
    }

    /** Uncompressed SEC1 point (04 || x || y) of an asymmetric credential. Firmware 5.6+. */
    fun publicKey(label: String): ByteArray {
        val r = send(INS_GET_PUBLIC_KEY, Tlv(TAG_LABEL, label(label)).bytes)
        return if (r.size == 64) byteArrayOf(4) + r else r
    }

    fun delete(mgmtKey: ByteArray, label: String) {
        send(INS_DELETE, Tlvs.encodeList(listOf(Tlv(TAG_MANAGEMENT_KEY, mgmtKey), Tlv(TAG_LABEL, label(label)))))
    }

    /** Change a credential's password with its current password. Firmware 5.8+. */
    fun changePassword(label: String, current: ByteArray, new: ByteArray) {
        if (!supportsChangePassword) throw UserFacingException("Changing a credential password needs firmware 5.8 or newer")
        send(INS_CHANGE_CREDENTIAL_PASSWORD, Tlvs.encodeList(listOf(Tlv(TAG_LABEL, label(label)),
            Tlv(TAG_CREDENTIAL_PASSWORD, password(current)), Tlv(TAG_CREDENTIAL_PASSWORD, password(new)))), p1 = 0)
    }

    /** Set a new password for a credential with the management key. Firmware 5.8+. */
    fun changePasswordAdmin(mgmtKey: ByteArray, label: String, new: ByteArray) {
        if (!supportsChangePassword) throw UserFacingException("Changing a credential password needs firmware 5.8 or newer")
        send(INS_CHANGE_CREDENTIAL_PASSWORD, Tlvs.encodeList(listOf(Tlv(TAG_LABEL, label(label)),
            Tlv(TAG_MANAGEMENT_KEY, mgmtKey), Tlv(TAG_CREDENTIAL_PASSWORD, password(new)))), p1 = 1)
    }

    fun putManagementKey(current: ByteArray, new: ByteArray) {
        require(new.size == MANAGEMENT_KEY_LEN) { "The management key must be 16 bytes" }
        send(INS_PUT_MANAGEMENT_KEY, Tlvs.encodeList(listOf(Tlv(TAG_MANAGEMENT_KEY, current), Tlv(TAG_MANAGEMENT_KEY, new))))
    }

    /** Delete every credential and restore the default management key. */
    fun reset() { send(INS_RESET, p1 = 0xde, p2 = 0xad) }

    companion object {
        const val MANAGEMENT_KEY_LEN = 16
        const val PASSWORD_LEN = 16
        val DEFAULT_MANAGEMENT_KEY = ByteArray(MANAGEMENT_KEY_LEN)

        private const val TAG_LABEL = 0x71
        private const val TAG_LABEL_LIST = 0x72
        private const val TAG_CREDENTIAL_PASSWORD = 0x73
        private const val TAG_ALGORITHM = 0x74
        private const val TAG_KEY_ENC = 0x75
        private const val TAG_KEY_MAC = 0x76
        private const val TAG_VERSION = 0x79
        private const val TAG_TOUCH = 0x7a
        private const val TAG_MANAGEMENT_KEY = 0x7b
        private const val TAG_PRIVATE_KEY = 0x7d

        private const val INS_PUT = 0x01
        private const val INS_DELETE = 0x02
        private const val INS_LIST = 0x05
        private const val INS_RESET = 0x06
        private const val INS_PUT_MANAGEMENT_KEY = 0x08
        private const val INS_GET_MANAGEMENT_KEY_RETRIES = 0x09
        private const val INS_GET_PUBLIC_KEY = 0x0a
        private const val INS_CHANGE_CREDENTIAL_PASSWORD = 0x0b

        fun label(label: String): ByteArray {
            val b = label.toByteArray(Charsets.UTF_8)
            if (b.isEmpty() || b.size > 64) throw UserFacingException("The label must be 1 to 64 bytes")
            return b
        }

        /** Credential passwords are up to 16 bytes, zero-padded (ykman `from_password`). */
        fun password(pw: ByteArray): ByteArray {
            if (pw.size > PASSWORD_LEN) throw UserFacingException("The credential password can be at most 16 bytes")
            return pw.copyOf(PASSWORD_LEN)
        }

        /** PBKDF2-HMAC-SHA256, salt "Yubico", 10 000 rounds, 32 bytes: K-ENC || K-MAC (YubiHSM's derivation). */
        fun deriveKeys(password: CharArray): ByteArray {
            val spec = PBEKeySpec(password, "Yubico".toByteArray(), 10_000, 256)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally { spec.clearPassword() }
        }
    }
}
