package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.application.Feature
import com.yubico.yubikit.piv.KeyType
import com.yubico.yubikit.piv.PivSession
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.DigestInfo
import java.security.MessageDigest

/**
 * PIV key types: which ones a key can hold, which can sign, how they are labelled, and what
 * FobHelm sends to the key when it signs a certificate or CSR. Plain code, no key needed, so
 * every type (including Ed25519, X25519, ML-DSA and ML-KEM from firmware 5.7/5.8+) is covered
 * by PivKeyTypesTest.
 */
object PivKeyTypes {

    /**
     * What the connected key can hold, in the order the UI lists them: 25519 and larger RSA
     * from 5.7, ML-DSA/ML-KEM on the PQC-ready key. [supports] is `PivSession::supports`.
     */
    fun supported(supports: (Feature<PivSession>) -> Boolean): List<KeyType> = buildList {
        add(KeyType.ECCP256)
        if (supports(PivSession.FEATURE_P384)) add(KeyType.ECCP384)
        if (supports(PivSession.FEATURE_CV25519)) { add(KeyType.ED25519); add(KeyType.X25519) }
        if (supports(PivSession.FEATURE_RSA_GENERATION)) {
            add(KeyType.RSA2048)
            if (supports(PivSession.FEATURE_RSA3072_RSA4096)) { add(KeyType.RSA3072); add(KeyType.RSA4096) }
        }
        if (supports(PivSession.FEATURE_MLDSA)) { add(KeyType.MLDSA44); add(KeyType.MLDSA65); add(KeyType.MLDSA87) }
        if (supports(PivSession.FEATURE_MLKEM)) { add(KeyType.MLKEM512); add(KeyType.MLKEM768); add(KeyType.MLKEM1024) }
    }

    /** Key types that can sign (and so get a self-signed certificate or CSR). X25519 and ML-KEM can't. */
    fun canSign(t: KeyType): Boolean =
        t != KeyType.X25519 && t != KeyType.MLKEM512 && t != KeyType.MLKEM768 && t != KeyType.MLKEM1024

    fun label(t: KeyType): String = when (t) {
        KeyType.ECCP256 -> "ECC P-256"
        KeyType.ECCP384 -> "ECC P-384"
        KeyType.ED25519 -> "Ed25519"
        KeyType.X25519 -> "X25519 (key agreement only)"
        KeyType.RSA1024 -> "RSA 1024"
        KeyType.RSA2048 -> "RSA 2048"
        KeyType.RSA3072 -> "RSA 3072"
        KeyType.RSA4096 -> "RSA 4096"
        KeyType.MLDSA44 -> "ML-DSA-44 (post-quantum)"
        KeyType.MLDSA65 -> "ML-DSA-65 (post-quantum)"
        KeyType.MLDSA87 -> "ML-DSA-87 (post-quantum)"
        KeyType.MLKEM512 -> "ML-KEM-512 (post-quantum, encryption only)"
        KeyType.MLKEM768 -> "ML-KEM-768 (post-quantum, encryption only)"
        KeyType.MLKEM1024 -> "ML-KEM-1024 (post-quantum, encryption only)"
    }

    /** Bouncy Castle signature algorithm name for certificates and CSRs signed by a key of type [t]. */
    fun signatureAlgorithm(t: KeyType): String = when (t) {
        KeyType.ECCP384 -> "SHA384WITHECDSA"
        KeyType.ECCP256 -> "SHA256WITHECDSA"
        KeyType.ED25519 -> "Ed25519"
        KeyType.MLDSA44 -> "ML-DSA-44"
        KeyType.MLDSA65 -> "ML-DSA-65"
        KeyType.MLDSA87 -> "ML-DSA-87"
        else -> "SHA256WITHRSA"
    }

    /**
     * The bytes sent to the key's raw sign operation for [data], matching [signatureAlgorithm]:
     * - ECDSA: the SHA-256 / SHA-384 digest.
     * - Ed25519 and ML-DSA: the whole message (they hash internally; ML-DSA with an empty context).
     * - RSA: PKCS#1 v1.5 padding `00 01 FF..FF 00 || DigestInfo(SHA-256)`, the length of the modulus.
     */
    fun signingInput(t: KeyType, data: ByteArray): ByteArray = when (t) {
        KeyType.ECCP256 -> sha("SHA-256", data)
        KeyType.ECCP384 -> sha("SHA-384", data)
        KeyType.ED25519, KeyType.MLDSA44, KeyType.MLDSA65, KeyType.MLDSA87 -> data
        KeyType.RSA1024, KeyType.RSA2048, KeyType.RSA3072, KeyType.RSA4096 ->
            pkcs1v15(sha("SHA-256", data), t.params.bitLength / 8)
        else -> throw UserFacingException("${label(t)} keys can't sign")
    }

    /** EMSA-PKCS1-v1_5 encoding of a SHA-256 [digest] for a modulus of [len] bytes. */
    fun pkcs1v15(digest: ByteArray, len: Int): ByteArray {
        val digestInfo = DigestInfo(AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256, DERNull.INSTANCE), digest).encoded
        require(len >= digestInfo.size + 11) { "modulus too short" }
        val padded = ByteArray(len)
        padded[0] = 0; padded[1] = 1
        val psEnd = len - digestInfo.size - 1
        for (i in 2 until psEnd) padded[i] = 0xff.toByte()
        padded[psEnd] = 0
        digestInfo.copyInto(padded, psEnd + 1)
        return padded
    }

    private fun sha(alg: String, d: ByteArray) = MessageDigest.getInstance(alg).digest(d)
}
