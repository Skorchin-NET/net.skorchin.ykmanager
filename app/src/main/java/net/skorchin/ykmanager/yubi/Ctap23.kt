package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.fido.ctap.Ctap2Session

// CTAP 2.3 (YubiKey firmware 5.8+) pieces of the FIDO screen, kept out of FidoFeature so they
// are plain code with unit tests (Ctap23Test): what the key reports in getInfo, and the stored
// read-only passkey-list tokens.

/** What a CTAP 2.3 key reports about itself in authenticatorGetInfo. */
data class Ctap23Info(
    val maxPinLength: Int? = null,
    val pinComplexityPolicy: Boolean? = null,
    val pinComplexityPolicyUrl: String? = null,
    val longTouchForReset: Boolean = false,
    val transportsForReset: List<String> = emptyList(),
    val attestationFormats: List<String> = emptyList(),
    val uvCountSinceLastPinEntry: Int? = null,
    val hasEncIdentifier: Boolean = false,
    val hasEncCredStoreState: Boolean = false,
) {
    val any: Boolean get() = maxPinLength != null || pinComplexityPolicy != null || pinComplexityPolicyUrl != null ||
        longTouchForReset || transportsForReset.isNotEmpty() || attestationFormats.isNotEmpty() ||
        uvCountSinceLastPinEntry != null || hasEncIdentifier || hasEncCredStoreState

    companion object {
        /** CTAP's maximum PIN length when a key doesn't state one (63 bytes). */
        const val CTAP_DEFAULT_MAX_PIN_LENGTH = 63

        fun from(info: Ctap2Session.InfoData): Ctap23Info = Ctap23Info(
            // YubiKit fills in the CTAP default (63) when the key doesn't send maxPINLength, so
            // only a different value is something the key actually reported.
            maxPinLength = runCatching { info.maxPinLength }.getOrNull()?.takeIf { it > 0 && it != CTAP_DEFAULT_MAX_PIN_LENGTH },
            pinComplexityPolicy = runCatching { info.pinComplexityPolicy }.getOrNull(),
            pinComplexityPolicyUrl = runCatching { info.pinComplexityPolicyUrl }.getOrNull()
                ?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() },
            longTouchForReset = runCatching { info.longTouchForReset }.getOrDefault(false),
            transportsForReset = runCatching { info.transportsForReset }.getOrNull().orEmpty(),
            attestationFormats = runCatching { info.attestationFormats }.getOrNull().orEmpty(),
            uvCountSinceLastPinEntry = runCatching { info.uvCountSinceLastPinEntry }.getOrNull(),
            hasEncIdentifier = runCatching { info.encIdentifier }.getOrNull() != null,
            hasEncCredStoreState = runCatching { info.getCredStoreStatePresent() }.getOrDefault(false),
        )

        /** encCredStoreState has no public getter; it is present when the key lists it in getInfo. */
        private fun Ctap2Session.InfoData.getCredStoreStatePresent(): Boolean =
            runCatching { getCredStoreState(ByteArray(32)) != null }.getOrDefault(false)
    }
}

/**
 * Read-only passkey-list tokens (CTAP 2.3 persistent PIN/UV auth token with only the PCMR
 * permission), keyed by the key's decrypted encIdentifier. A token can list passkeys and
 * nothing else: it can't sign in, delete, or change settings, and the key invalidates it
 * when the PIN changes or FIDO is reset. Stored only when the user opts in.
 *
 * Each entry is `hex(identifier) -> [protocol version byte] || token`, encrypted at rest by
 * [AccessKeyStore] (Android Keystore AES-GCM).
 */
class ReadOnlyTokens(private val store: Store) {

    /** Where the entries live: [AccessKeyStore] in the app, a map in tests. */
    interface Store {
        fun names(): Set<String>
        fun get(deviceId: String): ByteArray?
        fun put(deviceId: String, key: ByteArray)
        fun remove(deviceId: String)
        fun clear()
    }

    /** A stored token that belongs to the connected key. */
    class Found(val protocolVersion: Int, val token: ByteArray, val name: String)

    fun store(identifier: ByteArray, protocolVersion: Int, token: ByteArray) {
        store.put(hex(identifier), encode(protocolVersion, token))
    }

    /**
     * The stored token whose decrypted identifier matches the connected key. [identify] is
     * `InfoData.getIdentifier`: it decrypts the key's encIdentifier with a candidate token and
     * returns null (or throws) when the token isn't this key's.
     */
    fun find(identify: (ByteArray) -> ByteArray?): Found? {
        for (name in store.names()) {
            val (version, token) = decode(store.get(name) ?: continue) ?: continue
            val id = runCatching { identify(token) }.getOrNull() ?: continue
            if (hex(id) == name) return Found(version, token, name)
        }
        return null
    }

    /** Forget the token called [name], or every token when the connected key's isn't known. */
    fun forget(name: String?) {
        if (name != null) store.remove(name) else store.clear()
    }

    companion object {
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        fun encode(protocolVersion: Int, token: ByteArray): ByteArray = byteArrayOf(protocolVersion.toByte()) + token

        /** Protocol version and token, or null for an entry too short to hold both. */
        fun decode(blob: ByteArray): Pair<Int, ByteArray>? =
            if (blob.size < 2) null else blob[0].toInt() to blob.copyOfRange(1, blob.size)
    }
}
