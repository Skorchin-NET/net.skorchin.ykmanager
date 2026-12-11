package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.application.CommandException
import com.yubico.yubikit.fido.ctap.BioEnrollment
import com.yubico.yubikit.fido.ctap.ClientPin
import com.yubico.yubikit.fido.ctap.Config
import com.yubico.yubikit.fido.ctap.CredentialManagement
import com.yubico.yubikit.fido.ctap.Ctap2Session
import com.yubico.yubikit.fido.ctap.FingerprintBioEnrollment
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocol
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocolV1
import com.yubico.yubikit.fido.ctap.PinUvAuthProtocolV2
import com.yubico.yubikit.fido.ctap.RawCredentialManagement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Passkey(
    val rpId: String,
    val userName: String,
    val displayName: String?,
    val credentialId: Map<String, *>,
    /** Everything else the authenticator reported for this credential (details screen). */
    val details: PasskeyDetails,
)

/** Full CTAP 2.1 credential-management record for one discoverable credential. */
data class PasskeyDetails(
    val rpName: String?,
    val rpIdHash: ByteArray,
    val userId: ByteArray,
    val credentialIdBytes: ByteArray,
    val credentialType: String?,
    val transports: List<String>,
    /** COSE_Key map as stored on the key (integer labels). */
    val publicKey: Map<Any?, *>,
    val credProtect: Int?,
    val hasLargeBlobKey: Boolean,
)

data class Fingerprint(val templateId: ByteArray, val name: String) {
    val id: String get() = templateId.joinToString("") { "%02x".format(it) }
}

/** Progress of an ongoing fingerprint enrollment. */
data class EnrollProgress(
    val name: String,
    val remaining: Int? = null,
    val total: Int? = null,
    val feedback: String? = null,
    val done: Boolean = false,
    val failed: String? = null,
)

data class FidoState(
    val loaded: Boolean = false,
    val bioSupported: Boolean = false,
    val bioEnrolled: Boolean = false,
    val fingerprints: List<Fingerprint>? = null,  // null until unlocked with the PIN
    val maxFingerprintName: Int = 15,
    val versions: List<String> = emptyList(),
    val aaguid: String? = null,
    val pinSet: Boolean = false,
    val pinRetries: Int? = null,
    val minPinLength: Int = 4,
    val forcePinChange: Boolean = false,
    val remainingCredentials: Int? = null,
    val credMgmtSupported: Boolean = false,
    val alwaysUv: Boolean? = null,
    /** authenticatorConfig (CTAP 2.1): Always UV, minimum PIN length, force PIN change. */
    val configSupported: Boolean = false,
    /** How many RP IDs may receive the minimum PIN length (0 = not supported). */
    val maxMinPinRpIds: Int = 0,
    val passkeys: List<Passkey>? = null,   // null until unlocked with the PIN
    val existingCount: Int? = null,
    /** CTAP 2.3 (firmware 5.8+) facts; null/empty when the key doesn't report them. */
    val ctap23: Ctap23Info = Ctap23Info(),
    /** Enterprise attestation: null = not supported, false = supported but off, true = on. */
    val enterpriseAttestation: Boolean? = null,
    /** True when the passkey list came from the stored read-only token, without the PIN. */
    val listedWithoutPin: Boolean = false,
    /** The key supports read-only passkey-list tokens (CTAP 2.3 PCMR permission). */
    val pcmrSupported: Boolean = false,
    /** A read-only token for this key is stored on the phone. */
    val pcmrStored: Boolean = false,
)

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
        fun from(info: Ctap2Session.InfoData): Ctap23Info = Ctap23Info(
            maxPinLength = runCatching { info.maxPinLength }.getOrNull()?.takeIf { it > 0 },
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

class FidoFeature(private val core: YubiKeyCore, context: android.content.Context) {

    /**
     * Read-only passkey-list tokens (CTAP 2.3 persistent PIN/UV auth token with only the PCMR
     * permission), keyed by the key's decrypted encIdentifier. A token can list passkeys and
     * nothing else: it can't sign in, delete, or change settings, and the key invalidates it
     * when the PIN changes or FIDO is reset. Stored only when the user opts in.
     */
    private val roTokens = AccessKeyStore(context, "fido_readonly_tokens")

    /** The user ticked "list without the PIN next time" on the last unlock. */
    @Volatile private var rememberReadOnly = false

    private val _state = MutableStateFlow(FidoState())
    val state: StateFlow<FidoState> = _state.asStateFlow()

    /** PIN typed in to unlock passkeys, kept in memory only; see [SessionPin]. */
    private val sessionPin = SessionPin()

    private var rememberedPin: CharArray?
        get() {
            val pin = sessionPin.get(core.keyInfo.value?.serial)
            if (pin == null && sessionPin.forgotForOtherKey) {
                sessionPin.forgotForOtherKey = false
                core.usbLog("FIDO: a different key is connected; the PIN typed for the previous key was forgotten")
            }
            return pin
        }
        set(v) = sessionPin.set(v)

    private fun forgetPin() = sessionPin.forget()

    /** The PIN worked on the key that is connected now: tie it to that key. */
    private fun bindPin() = sessionPin.bind(core.keyInfo.value?.serial)

    fun clear() {
        _state.value = FidoState()
        forgetPin()
    }

    private fun protocol(info: Ctap2Session.InfoData): PinUvAuthProtocol =
        if (info.pinUvAuthProtocols.contains(2)) PinUvAuthProtocolV2() else PinUvAuthProtocolV1()

    suspend fun refresh(device: YubiKeyDevice) {
        val pin = rememberedPin
        _state.value = core.fido(device) { s ->
            val info = s.cachedInfo
            val opts = info.options
            val pinSet = opts["clientPin"] == true
            val cp = ClientPin(s, protocol(info))
            val retries = if (pinSet) runCatching { cp.pinRetries.count }.getOrNull() else null
            val cmSupported = CredentialManagement.isSupported(info)
            val bioSupported = BioEnrollment.isSupported(info)
            var passkeys: List<Passkey>? = null
            var existing: Int? = null
            var fingerprints: List<Fingerprint>? = null
            var maxName = 15
            val via = if (device is com.yubico.yubikit.android.transport.usb.UsbYubiKeyDevice) "USB" else "NFC"
            core.usbLog("FIDO read over $via: PIN set $pinSet, retries left $retries, PIN entered ${pin != null}, " +
                "PIN length ${pin?.size ?: 0}, list supported $cmSupported")
            if (pin != null && pinSet && cmSupported) {
                runCatching { enumerate(s, info, pin) }.onSuccess {
                    bindPin()
                    passkeys = it.first; existing = it.second
                    core.usbLog("passkeys listed over $via: ${it.second}")
                }.onFailure { e ->
                    rememberedPin = null
                    // Say why instead of silently going back to "Enter your PIN".
                    core.error("Couldn't list passkeys: ${YubiKeyCore.describe(e)}")
                }
            }
            if (pin != null && pinSet && bioSupported && rememberedPin != null) {
                runCatching {
                    val be = bioEnroll(s, info, pin)
                    maxName = runCatching { be.sensorInfo.maxTemplateFriendlyName }.getOrDefault(15)
                    be.enumerateEnrollments().map { (id, name) -> Fingerprint(id, name ?: "(unnamed)") }
                        .sortedBy { it.name }
                }.onSuccess { fingerprints = it; bindPin() }
            }
            val pcmr = CredentialManagement.isReadonlySupported(info) && info.encIdentifier != null
            var roListed = false
            if (pin != null && pinSet && pcmr && rememberReadOnly && passkeys != null) {
                rememberReadOnly = false
                runCatching { storeReadOnlyToken(s, info, pin) }
                    .onSuccess { core.usbLog("FIDO: read-only passkey-list token stored for this key") }
                    .onFailure { core.usbLog("FIDO: couldn't get a read-only token: ${YubiKeyCore.describe(it)}") }
            }
            val stored = if (pcmr) findReadOnlyToken(info) else null
            if (passkeys == null && pinSet && cmSupported && stored != null) {
                runCatching { enumerateWith(s, stored.first, stored.second) }.onSuccess {
                    passkeys = it.first; existing = it.second; roListed = true
                    core.usbLog("passkeys listed over $via with the read-only token: ${it.second}")
                }.onFailure { e ->
                    // PIN changed or FIDO reset: the key no longer accepts this token.
                    roTokens.remove(stored.third)
                    core.usbLog("FIDO: read-only token no longer accepted, forgotten (${YubiKeyCore.describe(e)})")
                }
            }
            FidoState(
                loaded = true,
                bioSupported = bioSupported,
                bioEnrolled = BioEnrollment.isConfigured(info),
                fingerprints = fingerprints,
                maxFingerprintName = maxName,
                versions = info.versions,
                aaguid = info.aaguid.joinToString("") { "%02x".format(it) }.let {
                    "${it.substring(0, 8)}-${it.substring(8, 12)}-${it.substring(12, 16)}-${it.substring(16, 20)}-${it.substring(20)}"
                },
                pinSet = pinSet,
                pinRetries = retries,
                minPinLength = info.minPinLength,
                forcePinChange = info.forcePinChange,
                remainingCredentials = info.remainingDiscoverableCredentials,
                credMgmtSupported = cmSupported,
                alwaysUv = opts["alwaysUv"] as? Boolean,
                configSupported = Config.isSupported(info),
                maxMinPinRpIds = info.maxRpidsForSetMinPinLength,
                passkeys = passkeys,
                existingCount = existing,
                ctap23 = Ctap23Info.from(info),
                enterpriseAttestation = opts["ep"] as? Boolean,
                listedWithoutPin = roListed,
                pcmrSupported = pcmr,
                pcmrStored = pcmr && (roListed || findReadOnlyToken(info) != null),
            )
        }
    }

    private fun credMgmt(s: Ctap2Session, info: Ctap2Session.InfoData, pin: CharArray): CredentialManagement {
        val proto = protocol(info)
        val cp = ClientPin(s, proto)
        val perms = if (ClientPin.isTokenSupported(info)) ClientPin.PIN_PERMISSION_CM else null
        val token = try {
            cp.getPinToken(pin, perms, null)
        } catch (e: CommandException) {
            throw UserFacingException("PIN was not accepted (${KeyErrors.ctap(e)}).")
        }
        lastToken = token
        return CredentialManagement(s, proto, token)
    }

    /** PIN/UV token of the most recent credMgmt() call, for RawCredentialManagement. */
    private var lastToken: ByteArray? = null

    private fun bioEnroll(s: Ctap2Session, info: Ctap2Session.InfoData, pin: CharArray): FingerprintBioEnrollment {
        val proto = protocol(info)
        val cp = ClientPin(s, proto)
        val perms = if (ClientPin.isTokenSupported(info)) ClientPin.PIN_PERMISSION_BE else null
        val token = try {
            cp.getPinToken(pin, perms, null)
        } catch (e: CommandException) {
            throw UserFacingException("PIN was not accepted (${KeyErrors.ctap(e)}).")
        }
        return FingerprintBioEnrollment(s, proto, token)
    }

    private fun enumerate(s: Ctap2Session, info: Ctap2Session.InfoData, pin: CharArray): Pair<List<Passkey>, Int> {
        val cm = credMgmt(s, info, pin)
        val count = cm.metadata.existingResidentCredentialsCount
        // Same token/protocol as cm, but keeps credProtect and large-blob information.
        return listPasskeys(s, cm.pinUvAuth, lastToken ?: error("no token"), count)
    }

    /** List passkeys with a stored read-only token; metadata may not be allowed, so count the list. */
    private fun enumerateWith(s: Ctap2Session, proto: PinUvAuthProtocol, token: ByteArray): Pair<List<Passkey>, Int> {
        val list = listPasskeys(s, proto, token, null).first
        return list to list.size
    }

    private fun listPasskeys(s: Ctap2Session, proto: PinUvAuthProtocol, token: ByteArray, count: Int?): Pair<List<Passkey>, Int> {
        val list = mutableListOf<Passkey>()
        if (count == null || count > 0) {
            val raw = RawCredentialManagement(s, proto, token)
            for (c in raw.enumerateAll()) {
                @Suppress("UNCHECKED_CAST")
                list += Passkey(
                    rpId = c.rp["id"] as? String ?: "?",
                    userName = c.user["name"] as? String ?: "(no name)",
                    displayName = c.user["displayName"] as? String,
                    credentialId = c.credentialId,
                    details = PasskeyDetails(
                        rpName = c.rp["name"] as? String,
                        rpIdHash = c.rpIdHash,
                        userId = c.user["id"] as? ByteArray ?: ByteArray(0),
                        credentialIdBytes = c.credentialId["id"] as? ByteArray ?: ByteArray(0),
                        credentialType = c.credentialId["type"] as? String,
                        transports = (c.credentialId["transports"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                        publicKey = c.publicKey,
                        credProtect = c.credProtect,
                        hasLargeBlobKey = c.largeBlobKey != null,
                    ),
                )
            }
        }
        return list.sortedWith(compareBy({ it.rpId }, { it.userName })) to (count ?: list.size)
    }

    // ------------------------------------------------------------------
    // Read-only passkey list without the PIN (CTAP 2.3 PPUAT + PCMR, firmware 5.8+)
    // ------------------------------------------------------------------

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** Ask the key for a persistent token with only the PCMR permission and store it. */
    private fun storeReadOnlyToken(s: Ctap2Session, info: Ctap2Session.InfoData, pin: CharArray) {
        val proto = protocol(info)
        val token = ClientPin(s, proto).getPinToken(pin, ClientPin.PIN_PERMISSION_PCMR, null)
        // encIdentifier is re-randomised on each getInfo; read it fresh.
        val id = s.info.getIdentifier(token) ?: throw UserFacingException("The key didn't report an identifier")
        roTokens.put(hex(id), byteArrayOf(proto.version.toByte()) + token)
    }

    /** The stored token whose decrypted encIdentifier matches the connected key, if any. */
    private fun findReadOnlyToken(info: Ctap2Session.InfoData): Triple<PinUvAuthProtocol, ByteArray, String>? {
        for (name in roTokens.names()) {
            val blob = roTokens.get(name) ?: continue
            if (blob.size < 2) continue
            val token = blob.copyOfRange(1, blob.size)
            val id = runCatching { info.getIdentifier(token) }.getOrNull() ?: continue
            if (hex(id) == name) {
                val proto = if (blob[0].toInt() == 2) PinUvAuthProtocolV2() else PinUvAuthProtocolV1()
                return Triple(proto, token, name)
            }
        }
        return null
    }

    /** Forget the read-only token for the connected key (or every token when none matches). */
    fun forgetReadOnly() {
        core.run("forget read-only access") { device ->
            val name = core.fido(device) { s -> findReadOnlyToken(s.cachedInfo)?.third }
            if (name != null) roTokens.remove(name) else roTokens.clear()
            _state.value = _state.value.copy(pcmrStored = false)
            if (rememberedPin == null) _state.value = _state.value.copy(passkeys = null, listedWithoutPin = false)
            core.toast("FobHelm will ask for the PIN again to list passkeys on this key")
        }
    }

    // ------------------------------------------------------------------
    // Enterprise attestation (authenticatorConfig, firmware 5.8: up to 16 RP IDs)
    // ------------------------------------------------------------------

    /**
     * Turn on enterprise attestation. It stays on until a FIDO reset. Only sites in the list
     * Yubico programmed into an Enterprise Edition key (or the platform's managed list) get it.
     */
    fun enableEnterpriseAttestation(pin: CharArray) {
        core.run("turn on enterprise attestation") { device ->
            core.fido(device) { s ->
                val info = s.cachedInfo
                if (!info.options.containsKey("ep")) throw UserFacingException("This key doesn't support enterprise attestation")
                if (info.options["ep"] == true) return@fido
                try { config(s, info, pin).enableEnterpriseAttestation() } catch (e: CommandException) {
                    throw UserFacingException("Could not turn on enterprise attestation (${KeyErrors.ctap(e)}).")
                }
            }
            core.toast("Enterprise attestation is on until the next FIDO reset")
        }
    }

    // ------------------------------------------------------------------
    // Security settings (authenticatorConfig, CTAP 2.1, firmware 5.4+)
    // ------------------------------------------------------------------

    private fun config(s: Ctap2Session, info: Ctap2Session.InfoData, pin: CharArray): Config {
        if (!Config.isSupported(info)) throw UserFacingException("This key doesn't support FIDO security settings (firmware 5.4+ needed)")
        if (info.options["clientPin"] != true) throw UserFacingException("Set a FIDO2 PIN first")
        val proto = protocol(info)
        val token = try {
            ClientPin(s, proto).getPinToken(pin, ClientPin.PIN_PERMISSION_ACFG, null)
        } catch (e: CommandException) {
            throw UserFacingException("PIN was not accepted (${KeyErrors.ctap(e)}).")
        }
        return Config(s, proto, token)
    }

    /** Turn "Always require user verification" on or off. */
    fun setAlwaysUv(pin: CharArray, enabled: Boolean) {
        core.run("change Always UV") { device ->
            val changed = core.fido(device) { s ->
                val info = s.cachedInfo
                val current = info.options["alwaysUv"] == true
                if (current != enabled) {
                    try { config(s, info, pin).toggleAlwaysUv() } catch (e: CommandException) {
                        throw UserFacingException("Could not change Always UV (${KeyErrors.ctap(e)}).")
                    }
                    true
                } else false
            }
            core.toast(when {
                !changed -> "Always UV was already ${if (enabled) "on" else "off"}"
                enabled -> "Always UV turned on: every sign-in now needs the PIN or a fingerprint"
                else -> "Always UV turned off"
            })
        }
    }

    /**
     * Raise the minimum PIN length, optionally tell some websites (RP IDs) about it, and/or
     * force a PIN change before the next use. The minimum can only be increased; a FIDO
     * reset is the only way to lower it again.
     */
    fun setPinPolicy(pin: CharArray, newMinLength: Int?, rpIds: List<String>, forceChange: Boolean) {
        core.run("change the PIN policy") { device ->
            core.fido(device) { s ->
                val info = s.cachedInfo
                if (newMinLength != null) {
                    if (newMinLength < info.minPinLength) {
                        throw UserFacingException("The minimum PIN length can only be increased (it is ${info.minPinLength} now)")
                    }
                    if (newMinLength > 63) throw UserFacingException("The minimum PIN length can be at most 63")
                }
                if (rpIds.size > info.maxRpidsForSetMinPinLength) {
                    throw UserFacingException(
                        if (info.maxRpidsForSetMinPinLength == 0) "This key can't share the minimum PIN length with websites"
                        else "At most ${info.maxRpidsForSetMinPinLength} website(s) can be listed"
                    )
                }
                try {
                    config(s, info, pin).setMinPinLength(
                        newMinLength?.takeIf { it != info.minPinLength },
                        rpIds.takeIf { it.isNotEmpty() },
                        if (forceChange) true else null,
                    )
                } catch (e: CommandException) {
                    throw UserFacingException("Could not change the PIN policy (${KeyErrors.ctap(e)}).")
                }
            }
            core.toast(buildString {
                append("PIN policy updated")
                if (newMinLength != null) append(". Minimum length: $newMinLength")
                if (forceChange) append(". The PIN must be changed before it can be used again")
            })
        }
    }

    fun unlock(pin: CharArray, rememberReadOnly: Boolean = false) {
        this.rememberReadOnly = rememberReadOnly
        rememberedPin = pin
        core.run("list your passkeys") { }
    }

    fun lock() {
        rememberedPin = null
        _state.value = _state.value.copy(passkeys = null, fingerprints = null, listedWithoutPin = false)
    }

    // ------------------------------------------------------------------
    // Fingerprints (YubiKey Bio)
    // ------------------------------------------------------------------

    private val _enroll = MutableStateFlow<EnrollProgress?>(null)
    val enroll: StateFlow<EnrollProgress?> = _enroll.asStateFlow()

    @Volatile private var cancelEnroll = false

    fun dismissEnroll() { _enroll.value = null }
    fun cancelEnroll() { cancelEnroll = true }

    /**
     * Enroll a new fingerprint. The key asks for several samples; each call to
     * capture() blocks until the sensor is touched, then reports quality
     * feedback. Over NFC enrollment is not possible (the sensor needs USB power).
     */
    fun enrollFingerprint(name: String) {
        val pin = rememberedPin ?: return core.error("Unlock with your PIN first")
        if (!core.isUsb) return core.error("Fingerprints can only be enrolled over USB")
        cancelEnroll = false
        _enroll.value = EnrollProgress(name)
        core.run("enroll a fingerprint") { device ->
            core.fido(device) { s ->
                val be = bioEnroll(s, s.cachedInfo, pin)
                val total = runCatching { be.sensorInfo.maxCaptureSamplesRequiredForEnroll }.getOrNull()
                _enroll.value = EnrollProgress(name, total, total)
                val ctx = be.enroll(30_000)
                var templateId: ByteArray? = null
                try {
                    while (templateId == null) {
                        if (cancelEnroll) {
                            runCatching { ctx.cancel() }
                            _enroll.value = null
                            return@fido
                        }
                        core.showTouchPrompt(true)
                        try {
                            templateId = ctx.capture(core.touchState())
                            _enroll.value = EnrollProgress(name, ctx.remaining, total, "Good sample")
                        } catch (e: FingerprintBioEnrollment.CaptureError) {
                            _enroll.value = EnrollProgress(name, ctx.remaining, total, captureFeedback(e.code))
                        } finally {
                            core.showTouchPrompt(false)
                        }
                    }
                } catch (e: Exception) {
                    runCatching { ctx.cancel() }
                    _enroll.value = EnrollProgress(name, failed = describeEnrollError(e))
                    throw UserFacingException("Enrollment failed: ${describeEnrollError(e)}")
                }
                if (name.isNotBlank()) runCatching { be.setName(templateId, name) }
                _enroll.value = EnrollProgress(name, 0, total, done = true)
            }
            core.toast("Fingerprint \"$name\" enrolled")
        }
    }

    private fun describeEnrollError(e: Exception): String = when (e) {
        is CommandException -> KeyErrors.ctap(e)
        else -> YubiKeyCore.describe(e)
    }

    private fun captureFeedback(code: Int): String = when (code) {
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_HIGH -> "Move your finger lower"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_LOW -> "Move your finger higher"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_LEFT -> "Move your finger to the right"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_RIGHT -> "Move your finger to the left"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_FAST -> "Too fast, hold a little longer"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_SLOW -> "Too slow, lift and try again"
        FingerprintBioEnrollment.FEEDBACK_FP_POOR_QUALITY -> "Poor quality, try again"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_SKEWED -> "Finger was skewed, straighten it"
        FingerprintBioEnrollment.FEEDBACK_FP_TOO_SHORT -> "Touch was too short"
        FingerprintBioEnrollment.FEEDBACK_FP_MERGE_FAILURE -> "Could not merge sample, try again"
        FingerprintBioEnrollment.FEEDBACK_FP_EXISTS -> "This fingerprint is already enrolled"
        FingerprintBioEnrollment.FEEDBACK_NO_USER_ACTIVITY -> "No touch detected, try again"
        FingerprintBioEnrollment.FEEDBACK_NO_UP_TRANSITION -> "Lift your finger between samples"
        else -> "Sample not accepted (code $code), try again"
    }

    fun renameFingerprint(fp: Fingerprint, newName: String) {
        val pin = rememberedPin ?: return core.error("Unlock with your PIN first")
        core.run("rename the fingerprint") { device ->
            core.fido(device) { s -> bioEnroll(s, s.cachedInfo, pin).setName(fp.templateId, newName) }
            core.toast("Fingerprint renamed")
        }
    }

    fun deleteFingerprint(fp: Fingerprint) {
        val pin = rememberedPin ?: return core.error("Unlock with your PIN first")
        core.run("delete the fingerprint") { device ->
            core.fido(device) { s -> bioEnroll(s, s.cachedInfo, pin).removeEnrollment(fp.templateId) }
            core.toast("Fingerprint \"${fp.name}\" deleted")
        }
    }

    fun setPin(newPin: CharArray) {
        core.run("set the FIDO2 PIN") { device ->
            core.fido(device) { s ->
                val info = s.cachedInfo
                if (newPin.size < info.minPinLength) throw UserFacingException("PIN must be at least ${info.minPinLength} characters")
                ClientPin(s, protocol(info)).setPin(newPin)
            }
            core.toast("FIDO2 PIN set")
        }
    }

    fun changePin(current: CharArray, newPin: CharArray) {
        core.run("change the FIDO2 PIN") { device ->
            core.fido(device) { s ->
                val info = s.cachedInfo
                if (newPin.size < info.minPinLength) throw UserFacingException("PIN must be at least ${info.minPinLength} characters")
                try {
                    ClientPin(s, protocol(info)).changePin(current, newPin)
                } catch (e: CommandException) {
                    throw UserFacingException("Could not change PIN (${KeyErrors.ctap(e)}).")
                }
            }
            if (rememberedPin != null) { rememberedPin = newPin; bindPin() }
            core.toast("FIDO2 PIN changed")
        }
    }

    fun delete(passkey: Passkey, pinIn: CharArray? = null) {
        val pin = rememberedPin ?: pinIn ?: return core.error("Unlock with your PIN first")
        core.run("delete the passkey") { device ->
            core.fido(device) { s -> credMgmt(s, s.cachedInfo, pin).deleteCredential(passkey.credentialId) }
            // Reflect the deletion immediately; the refresh that follows may not reach the key over NFC.
            _state.value = _state.value.copy(
                passkeys = _state.value.passkeys?.filterNot { it.credentialId == passkey.credentialId },
                existingCount = _state.value.existingCount?.let { (it - 1).coerceAtLeast(0) },
            )
            core.toast("Passkey for ${passkey.rpId} deleted")
        }
    }

    /** FIDO reset must happen within seconds of the key being powered up. */
    fun reset() {
        core.runOnFreshInsert("reset FIDO") { device ->
            core.showTouchPrompt(true)
            core.fido(device) { s -> s.reset(core.touchState()) }
            rememberedPin = null
            core.toast("FIDO application reset. All passkeys and the PIN were removed.")
        }
    }
}

object KeyErrors {
    fun ctap(e: CommandException): String {
        val m = e.message ?: return e.javaClass.simpleName
        return when {
            m.contains("0x31") || m.contains("PIN_INVALID", true) -> "wrong PIN"
            m.contains("0x32") || m.contains("PIN_BLOCKED", true) -> "PIN blocked, reset FIDO to recover"
            m.contains("0x34") || m.contains("PIN_AUTH_BLOCKED", true) -> "too many wrong attempts, remove and reinsert the key"
            m.contains("0x37") || m.contains("PIN_POLICY", true) -> "PIN does not meet the policy"
            m.contains("0x30") || m.contains("NOT_ALLOWED", true) -> "not allowed. Reset must happen right after inserting the key"
            else -> m
        }
    }
}
