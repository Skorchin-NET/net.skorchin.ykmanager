package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.application.Feature
import com.yubico.yubikit.piv.KeyType
import com.yubico.yubikit.piv.PivSession
import org.bouncycastle.operator.DefaultSignatureAlgorithmIdentifierFinder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import javax.crypto.Cipher

class PivKeyTypesTest {

    private fun keyWith(vararg f: Feature<PivSession>): (Feature<PivSession>) -> Boolean = { it in f }

    // --- What a key can hold -------------------------------------------------------------------

    @Test fun oldestKeysOfferP256Only() {
        assertEquals(listOf(KeyType.ECCP256), PivKeyTypes.supported(keyWith()))
    }

    @Test fun yubiKey5Before57() {
        val t = PivKeyTypes.supported(keyWith(PivSession.FEATURE_P384, PivSession.FEATURE_RSA_GENERATION))
        assertEquals(listOf(KeyType.ECCP256, KeyType.ECCP384, KeyType.RSA2048), t)
    }

    @Test fun firmware57AddsCurve25519AndLargerRsa() {
        val t = PivKeyTypes.supported(keyWith(PivSession.FEATURE_P384, PivSession.FEATURE_CV25519,
            PivSession.FEATURE_RSA_GENERATION, PivSession.FEATURE_RSA3072_RSA4096))
        assertEquals(listOf(KeyType.ECCP256, KeyType.ECCP384, KeyType.ED25519, KeyType.X25519,
            KeyType.RSA2048, KeyType.RSA3072, KeyType.RSA4096), t)
    }

    @Test fun largerRsaNeedsRsaGeneration() {
        val t = PivKeyTypes.supported(keyWith(PivSession.FEATURE_RSA3072_RSA4096))
        assertFalse(KeyType.RSA3072 in t)
        assertFalse(KeyType.RSA4096 in t)
    }

    @Test fun pqcReadyKeyListsMlDsaAndMlKemLast() {
        val t = PivKeyTypes.supported(keyWith(PivSession.FEATURE_P384, PivSession.FEATURE_MLDSA, PivSession.FEATURE_MLKEM))
        assertEquals(listOf(KeyType.ECCP256, KeyType.ECCP384,
            KeyType.MLDSA44, KeyType.MLDSA65, KeyType.MLDSA87,
            KeyType.MLKEM512, KeyType.MLKEM768, KeyType.MLKEM1024), t)
    }

    // --- Signing -------------------------------------------------------------------------------

    @Test fun x25519AndMlKemCannotSign() {
        val cannot = setOf(KeyType.X25519, KeyType.MLKEM512, KeyType.MLKEM768, KeyType.MLKEM1024)
        for (t in KeyType.values()) assertEquals(t.name, t !in cannot, PivKeyTypes.canSign(t))
        for (t in cannot) {
            try { PivKeyTypes.signingInput(t, byteArrayOf(1)); fail(t.name) } catch (_: UserFacingException) {}
        }
    }

    @Test fun everyTypeHasADistinctLabel() {
        val labels = KeyType.values().map { PivKeyTypes.label(it) }
        assertTrue(labels.all { it.isNotBlank() })
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(PivKeyTypes.label(KeyType.X25519).contains("key agreement only"))
        assertTrue(PivKeyTypes.label(KeyType.MLKEM768).contains("encryption only"))
    }

    @Test fun everySigningTypeHasAnAlgorithmBouncyCastleKnows() {
        val finder = DefaultSignatureAlgorithmIdentifierFinder()
        for (t in KeyType.values().filter { PivKeyTypes.canSign(it) }) {
            val name = PivKeyTypes.signatureAlgorithm(t)
            val id = finder.find(name)
            assertTrue("$t -> $name", id.algorithm.id.isNotEmpty())
        }
        assertEquals("Ed25519", PivKeyTypes.signatureAlgorithm(KeyType.ED25519))
        assertEquals("ML-DSA-65", PivKeyTypes.signatureAlgorithm(KeyType.MLDSA65))
    }

    @Test fun ecdsaSignsTheMatchingDigest() {
        val data = "tbs certificate".toByteArray()
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(data), PivKeyTypes.signingInput(KeyType.ECCP256, data))
        assertArrayEquals(MessageDigest.getInstance("SHA-384").digest(data), PivKeyTypes.signingInput(KeyType.ECCP384, data))
    }

    @Test fun ed25519AndMlDsaSignTheWholeMessage() {
        val data = ByteArray(300) { it.toByte() }
        for (t in listOf(KeyType.ED25519, KeyType.MLDSA44, KeyType.MLDSA65, KeyType.MLDSA87)) {
            assertArrayEquals(t.name, data, PivKeyTypes.signingInput(t, data))
        }
    }

    /** Pad as FobHelm does, do the raw RSA operation the key does, and check a standard verifier accepts it. */
    @Test fun rsaPaddingVerifiesAsSha256WithRsa() {
        val data = "tbs certificate".toByteArray()
        for ((t, bits) in listOf(KeyType.RSA2048 to 2048, KeyType.RSA3072 to 3072)) {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()
            val input = PivKeyTypes.signingInput(t, data)
            assertEquals(bits / 8, input.size)
            assertEquals((kp.public as RSAPublicKey).modulus.bitLength(), bits)
            val raw = Cipher.getInstance("RSA/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, kp.private) }.doFinal(input)
            val ok = Signature.getInstance("SHA256withRSA").apply { initVerify(kp.public); update(data) }.verify(raw)
            assertTrue("$t signature must verify", ok)
        }
    }

    @Test fun pkcs1PaddingLayout() {
        val p = PivKeyTypes.pkcs1v15(ByteArray(32) { 7 }, 256)
        assertEquals(0, p[0].toInt()); assertEquals(1, p[1].toInt())
        val zero = (2 until p.size).first { p[it] == 0.toByte() }
        assertTrue((2 until zero).all { p[it] == 0xff.toByte() })
        assertTrue("at least 8 bytes of FF", zero - 2 >= 8)
        try { PivKeyTypes.pkcs1v15(ByteArray(32), 40); fail() } catch (_: IllegalArgumentException) {}
    }
}
