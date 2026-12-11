package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.Version
import com.yubico.yubikit.core.YubiKeyDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.sec.ECPrivateKey
import org.bouncycastle.asn1.sec.SECObjectIdentifiers
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import java.io.StringReader

data class HsmAuthState(
    val loaded: Boolean = false,
    val version: Version? = null,
    val managementKeyRetries: Int? = null,
    val credentials: List<HsmAuthSession.Credential> = emptyList(),
    val supportsAsymmetric: Boolean = false,
    val supportsChangePassword: Boolean = false,
)

/** Kinds of credential the add dialog can create. */
enum class HsmCredentialKind { DERIVED, SYMMETRIC, GENERATE_EC, IMPORT_EC }

class HsmAuthFeature(private val core: YubiKeyCore) {

    private val _state = MutableStateFlow(HsmAuthState())
    val state: StateFlow<HsmAuthState> = _state.asStateFlow()

    fun clear() { _state.value = HsmAuthState() }

    suspend fun refresh(device: YubiKeyDevice) {
        _state.value = core.smartCard(device) { conn -> read(HsmAuthSession(conn, core.scpFor(conn))) }
    }

    private fun read(s: HsmAuthSession) = HsmAuthState(
        loaded = true,
        version = s.version,
        managementKeyRetries = runCatching { s.managementKeyRetries() }.getOrNull(),
        credentials = s.listCredentials().sortedBy { it.label.lowercase() },
        supportsAsymmetric = s.supportsAsymmetric,
        supportsChangePassword = s.supportsChangePassword,
    )

    private fun op(name: String, done: String, block: (HsmAuthSession) -> Unit) {
        core.run(name) { device ->
            core.smartCard(device) { conn ->
                val s = HsmAuthSession(conn, core.scpFor(conn))
                try {
                    block(s)
                } catch (e: HsmAuthSession.WrongSecret) {
                    throw UserFacingException("Wrong management key or password. ${e.retriesLeft} attempt(s) remaining.")
                }
            }
            core.toast(done)
        }
    }

    fun addCredential(
        kind: HsmCredentialKind, mgmtKeyHex: String, label: String, password: CharArray, touch: Boolean,
        derivationPassword: CharArray? = null, encHex: String = "", macHex: String = "", privateKeyPem: String = "",
    ) {
        val mgmt = parseKey(mgmtKeyHex)
        val pw = String(password).toByteArray(Charsets.UTF_8)
        password.fill(' ')
        op("add the credential", "Credential \"$label\" added") { s ->
            try {
                when (kind) {
                    HsmCredentialKind.DERIVED -> s.putDerived(mgmt, label,
                        derivationPassword?.takeIf { it.isNotEmpty() } ?: throw UserFacingException("Enter the derivation password"), pw, touch)
                    HsmCredentialKind.SYMMETRIC -> s.putSymmetric(mgmt, label, parseHex(encHex, "encryption key"), parseHex(macHex, "MAC key"), pw, touch)
                    HsmCredentialKind.GENERATE_EC -> s.generateAsymmetric(mgmt, label, pw, touch)
                    HsmCredentialKind.IMPORT_EC -> s.putAsymmetric(mgmt, label, parseP256Private(privateKeyPem), pw, touch)
                }
            } finally {
                derivationPassword?.fill(' '); pw.fill(0); mgmt.fill(0)
            }
        }
    }

    fun delete(mgmtKeyHex: String, label: String) {
        val mgmt = parseKey(mgmtKeyHex)
        op("delete the credential", "Credential \"$label\" deleted") { s -> try { s.delete(mgmt, label) } finally { mgmt.fill(0) } }
    }

    fun changePassword(label: String, current: CharArray, new: CharArray) {
        val c = String(current).toByteArray(); val n = String(new).toByteArray()
        current.fill(' '); new.fill(' ')
        op("change the credential password", "Password for \"$label\" changed") { s ->
            try { s.changePassword(label, c, n) } finally { c.fill(0); n.fill(0) }
        }
    }

    fun changePasswordAdmin(mgmtKeyHex: String, label: String, new: CharArray) {
        val mgmt = parseKey(mgmtKeyHex); val n = String(new).toByteArray()
        new.fill(' ')
        op("set the credential password", "Password for \"$label\" set") { s ->
            try { s.changePasswordAdmin(mgmt, label, n) } finally { mgmt.fill(0); n.fill(0) }
        }
    }

    fun changeManagementKey(currentHex: String, newHex: String) {
        val cur = parseKey(currentHex); val new = parseKey(newHex)
        op("change the management key", "Management key changed") { s ->
            try { s.putManagementKey(cur, new) } finally { cur.fill(0); new.fill(0) }
        }
    }

    fun exportPublicKey(label: String) {
        core.run(name = "read the public key", refresh = false) { device ->
            val point = core.smartCard(device) { conn -> HsmAuthSession(conn, core.scpFor(conn)).publicKey(label) }
            core.offerExport(ExportFile("${safeName(label)}-public.pem", "application/x-pem-file", PivFeature.pem("PUBLIC KEY", p256Spki(point))))
        }
    }

    fun reset() = op("reset YubiHSM Auth", "YubiHSM Auth reset. All credentials deleted and the management key is back to the default.") { it.reset() }

    companion object {
        fun safeName(label: String) = label.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "credential" }

        /** Empty input means the factory-default all-zero key. */
        fun parseKey(hex: String): ByteArray {
            val h = hex.filterNot { it.isWhitespace() }
            if (h.isEmpty()) return HsmAuthSession.DEFAULT_MANAGEMENT_KEY.copyOf()
            val b = parseHex(h, "management key")
            if (b.size != HsmAuthSession.MANAGEMENT_KEY_LEN) throw UserFacingException("The management key must be 32 hex characters (16 bytes)")
            return b
        }

        fun parseHex(hex: String, what: String): ByteArray {
            val h = hex.filterNot { it.isWhitespace() || it == ':' }
            if (h.length % 2 != 0 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' })
                throw UserFacingException("The $what must be hexadecimal")
            val b = h.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            if (what != "management key" && b.size != 16) throw UserFacingException("The $what must be 32 hex characters (16 bytes)")
            return b
        }

        /** SubjectPublicKeyInfo DER for an uncompressed P-256 point. */
        fun p256Spki(point: ByteArray): ByteArray = SubjectPublicKeyInfo(
            AlgorithmIdentifier(X9ObjectIdentifiers.id_ecPublicKey, SECObjectIdentifiers.secp256r1), point,
        ).encoded

        /** Pull the 32-byte scalar out of an unencrypted P-256 private key in PEM (SEC1 or PKCS#8). */
        fun parseP256Private(pem: String): ByteArray {
            val obj = runCatching { PEMParser(StringReader(pem)).use { it.readObject() } }.getOrNull()
            val info: PrivateKeyInfo = when (obj) {
                is PEMKeyPair -> obj.privateKeyInfo
                is PrivateKeyInfo -> obj
                else -> throw UserFacingException("Paste an unencrypted EC P-256 private key in PEM format")
            }
            if (info.privateKeyAlgorithm.parameters?.toASN1Primitive() != SECObjectIdentifiers.secp256r1)
                throw UserFacingException("Only EC P-256 (prime256v1) keys can be imported")
            val d = ECPrivateKey.getInstance(info.parsePrivateKey()).key.toByteArray()
            val s = if (d.size > 32) d.copyOfRange(d.size - 32, d.size) else ByteArray(32 - d.size) + d
            d.fill(0)
            return s
        }
    }
}
