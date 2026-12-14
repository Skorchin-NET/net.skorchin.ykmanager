package net.skorchin.ykmanager.yubi

import androidx.core.content.edit
import com.yubico.yubikit.core.Version
import com.yubico.yubikit.oath.AccessKey
import com.yubico.yubikit.oath.Code
import com.yubico.yubikit.oath.Credential
import com.yubico.yubikit.oath.CredentialData
import com.yubico.yubikit.oath.HashAlgorithm
import com.yubico.yubikit.oath.OathSession
import com.yubico.yubikit.oath.OathType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class OathEntry(val credential: Credential, val code: Code?) {
    val issuer: String? get() = credential.issuer
    val name: String get() = credential.accountName
    val isTotp: Boolean get() = credential.oathType == OathType.TOTP
}

data class OathState(
    val loaded: Boolean = false,
    val version: Version? = null,
    val deviceId: String? = null,
    val hasPassword: Boolean = false,
    val locked: Boolean = false,
    /** True when the password is remembered on this phone for this key. */
    val remembered: Boolean = false,
    val entries: List<OathEntry> = emptyList(),
    val readAt: Long = 0,
)

/** Parameters for a new account entered manually. */
data class NewAccount(
    val issuer: String,
    val name: String,
    val secretBase32: String,
    val type: OathType,
    val algorithm: HashAlgorithm,
    val digits: Int,
    val period: Int,
    val requireTouch: Boolean,
)

class OathFeature(private val core: YubiKeyCore, context: android.content.Context) {

    private val _state = MutableStateFlow(OathState())
    val state: StateFlow<OathState> = _state.asStateFlow()

    /** Derived access keys for this app session, keyed by device ID. Survives key removal. */
    private val accessKeys = mutableMapOf<String, ByteArray>()

    /** Keys the user asked to remember on this phone (encrypted, persistent). */
    private val store = AccessKeyStore(context)

    /** Pinned (favorite) accounts, as "deviceId/credentialIdHex". Stored on this phone only. */
    private val favPrefs = context.getSharedPreferences("oath_favorites", android.content.Context.MODE_PRIVATE)
    private val _favorites = MutableStateFlow(favPrefs.getStringSet(FAV_KEY, emptySet()).orEmpty().toSet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    fun isFavorite(deviceId: String?, entry: OathEntry, favs: Set<String> = _favorites.value) =
        deviceId != null && favoriteKey(deviceId, entry) in favs

    fun toggleFavorite(entry: OathEntry) {
        val id = _state.value.deviceId ?: return
        val k = favoriteKey(id, entry)
        val next = _favorites.value.let { if (k in it) it - k else it + k }
        _favorites.value = next
        favPrefs.edit { putStringSet(FAV_KEY, next) }
    }

    private fun dropFavorite(deviceId: String?, entry: OathEntry) {
        if (deviceId == null) return
        val k = favoriteKey(deviceId, entry)
        if (k !in _favorites.value) return
        _favorites.value = _favorites.value - k
        favPrefs.edit { putStringSet(FAV_KEY, _favorites.value) }
    }

    /** Called when the key is removed or another key appears: drop the shown state only. */
    fun clear() {
        _state.value = OathState()
    }

    /** The access key known for a device: this session's first, then the remembered one. */
    private fun knownKey(deviceId: String): ByteArray? =
        accessKeys[deviceId] ?: store.get(deviceId)?.also { accessKeys[deviceId] = it }

    private fun forgetKey(deviceId: String) {
        accessKeys.remove(deviceId)
        store.remove(deviceId)
    }

    private fun rememberKey(deviceId: String, key: ByteArray, persist: Boolean) {
        accessKeys[deviceId] = key
        if (persist) store.put(deviceId, key) else store.remove(deviceId)
    }

    // HMAC-SHA1 is mandated by the YubiKey OATH protocol for the access-key challenge
    // (YKOATH VALIDATE); it is not a choice this app can make.
    private fun accessKey(key: ByteArray) = AccessKey { challenge ->
        Mac.getInstance("HmacSHA1").run { // nosemgrep: mobsf.mobsfscan.kotlin.crypto.android_kotlin_sha1
            init(SecretKeySpec(key, "HmacSHA1"))
            doFinal(challenge)
        }
    }

    /** Opens an OATH session, unlocking it with a remembered key when possible. */
    private suspend fun <T> withOath(
        device: com.yubico.yubikit.core.YubiKeyDevice,
        requireUnlocked: Boolean = true,
        block: (OathSession) -> T,
    ): T = core.smartCard(device) { conn ->
        val s = OathSession(conn, core.scpFor(conn))
        if (s.isLocked) {
            val k = knownKey(s.deviceId)
            if (k == null || !s.unlock(accessKey(k))) {
                if (k != null) forgetKey(s.deviceId) // the password changed elsewhere
                if (requireUnlocked) throw UserFacingException("The OATH application is password protected. Unlock it first.")
            }
        }
        block(s)
    }

    suspend fun refresh(device: com.yubico.yubikit.core.YubiKeyDevice) {
        _state.value = core.smartCard(device) { conn ->
            val s = OathSession(conn, core.scpFor(conn))
            var locked = s.isLocked
            if (locked) {
                knownKey(s.deviceId)?.let { k -> if (s.unlock(accessKey(k))) locked = false else forgetKey(s.deviceId) }
            }
            // The key leaves touch-required codes out of a bulk read, so keep any code the user
            // just generated with a touch for as long as it's valid instead of locking the card again.
            val now = System.currentTimeMillis()
            val kept = _state.value.takeIf { it.deviceId == s.deviceId }?.entries.orEmpty()
                .filter { it.credential.isTouchRequired && it.code != null && it.code.validUntil > now }
                .associate { it.credential to it.code }
            val entries = if (locked) emptyList() else s.calculateCodes()
                .map { (cred, code) -> OathEntry(cred, code ?: kept[cred]) }
                .filter { !it.name.startsWith("_hidden:") }
                .sortedWith(compareBy({ (it.issuer ?: it.name).lowercase() }, { it.name.lowercase() }))
            OathState(
                loaded = true,
                version = s.version,
                deviceId = s.deviceId,
                hasPassword = s.isAccessKeySet,
                locked = locked,
                remembered = store.contains(s.deviceId),
                entries = entries,
                readAt = System.currentTimeMillis(),
            )
        }
    }

    fun unlock(password: CharArray, remember: Boolean) {
        core.run("unlock accounts") { device ->
            core.smartCard(device) { conn ->
                val s = OathSession(conn, core.scpFor(conn))
                val key = s.deriveAccessKey(password)
                if (!s.unlock(accessKey(key))) throw UserFacingException("Wrong password")
                rememberKey(s.deviceId, key, remember)
            }
            core.toast(if (remember) "Unlocked and remembered on this phone" else "Unlocked")
        }
    }

    fun calculate(entry: OathEntry) {
        // No re-read afterwards: it would only replace the code just shown (see refresh).
        core.run("calculate a code", refresh = false) { device ->
            if (entry.credential.isTouchRequired) core.showTouchPrompt(true)
            val code = withOath(device) { it.calculateCode(entry.credential) }
            core.showTouchPrompt(false)
            _state.value = _state.value.copy(entries = _state.value.entries.map {
                if (it.credential == entry.credential) it.copy(code = code) else it
            })
        }
    }

    fun add(acc: NewAccount) {
        core.run("add the account") { device ->
            val secret = runCatching { com.yubico.yubikit.oath.Base32.decode(acc.secretBase32.uppercase().replace(" ", "").trimEnd('=')) }
                .getOrElse { throw UserFacingException("The secret is not valid base32") }
            val data = CredentialData(
                acc.name, acc.type, acc.algorithm, secret, acc.digits, acc.period, 0,
                acc.issuer.ifBlank { null },
            )
            withOath(device) { it.putCredential(data, acc.requireTouch) }
            core.toast("Account added")
        }
    }

    fun addFromUri(uri: String, requireTouch: Boolean) {
        core.run("add the account") { device ->
            val data = runCatching { CredentialData.parseUri(URI(uri.trim())) }
                .getOrElse { throw UserFacingException("Not a valid otpauth:// link: ${it.message}") }
            withOath(device) { it.putCredential(data, requireTouch) }
            core.toast("Added ${data.issuer?.let { "$it: " } ?: ""}${data.accountName}")
        }
    }

    /** Add several accounts (for example from a Google Authenticator export) in one go. */
    fun addMany(uris: List<String>, requireTouch: Boolean) {
        core.run("add the accounts") { device ->
            val parsed = uris.map { uri ->
                runCatching { CredentialData.parseUri(URI(uri.trim())) }
                    .getOrElse { throw UserFacingException("Not a valid otpauth:// link: ${it.message}") }
            }
            val failed = mutableListOf<String>()
            withOath(device) { s ->
                for (d in parsed) {
                    runCatching { s.putCredential(d, requireTouch) }
                        .onFailure { failed += "${d.issuer?.let { "$it: " } ?: ""}${d.accountName} (${it.message})" }
                }
            }
            if (failed.isEmpty()) core.toast("Added ${parsed.size} accounts")
            else throw UserFacingException("Added ${parsed.size - failed.size} of ${parsed.size} accounts. Failed: ${failed.joinToString("; ")}")
        }
    }

    fun rename(entry: OathEntry, issuer: String, name: String) {
        core.run("rename the account") { device ->
            withOath(device) { it.renameCredential(entry.credential, name, issuer.ifBlank { null }) }
            val id = _state.value.deviceId
            if (id != null && isFavorite(id, entry)) {
                val next = _favorites.value - favoriteKey(id, entry) + favoriteKey(id, issuer.ifBlank { null }, name)
                _favorites.value = next
                favPrefs.edit { putStringSet(FAV_KEY, next) }
            }
            core.toast("Account renamed")
        }
    }

    fun delete(entry: OathEntry) {
        core.run("delete the account") { device ->
            withOath(device) { s ->
                // The key itself doesn't ask for a touch to delete, so for a touch-protected
                // account we ask for one first: calculating a code only succeeds after a tap,
                // which proves the key is in hand. No tap (timeout or cancel) means no delete.
                if (entry.credential.isTouchRequired) {
                    core.showTouchPrompt(true)
                    try {
                        s.calculateCode(entry.credential)
                    } catch (e: Exception) {
                        throw UserFacingException("Not deleted: touch the key when it blinks to confirm deleting a touch-protected account (${e.message ?: e.javaClass.simpleName})")
                    } finally {
                        core.showTouchPrompt(false)
                    }
                }
                s.deleteCredential(entry.credential)
            }
            dropFavorite(_state.value.deviceId, entry)
            core.toast("Account deleted")
        }
    }

    fun setPassword(current: CharArray?, new: CharArray) {
        core.run("set the password") { device ->
            core.smartCard(device) { conn ->
                val s = OathSession(conn, core.scpFor(conn))
                if (s.isLocked) {
                    val ok = current?.let { s.unlock(accessKey(s.deriveAccessKey(it))) }
                        ?: knownKey(s.deviceId)?.let { s.unlock(accessKey(it)) } ?: false
                    if (!ok) throw UserFacingException("Current password is wrong")
                }
                val key = s.deriveAccessKey(new)
                s.setAccessKey(key)
                // Keep it remembered if the old one was.
                rememberKey(s.deviceId, key, persist = store.contains(s.deviceId))
            }
            core.toast("Password set")
        }
    }

    fun removePassword(current: CharArray) {
        core.run("remove the password") { device ->
            core.smartCard(device) { conn ->
                val s = OathSession(conn, core.scpFor(conn))
                if (s.isLocked && !s.unlock(accessKey(s.deriveAccessKey(current)))) {
                    throw UserFacingException("Wrong password")
                }
                s.deleteAccessKey()
                forgetKey(s.deviceId)
            }
            core.toast("Password removed")
        }
    }

    fun forgetPassword() {
        _state.value.deviceId?.let { forgetKey(it) }
        _state.value = _state.value.copy(locked = _state.value.hasPassword, remembered = false, entries = emptyList())
        core.toast("Password forgotten on this phone")
    }

    fun reset() {
        core.run("reset the OATH application") { device ->
            core.smartCard(device) { conn -> val s = OathSession(conn, core.scpFor(conn)); forgetKey(s.deviceId); s.reset() }
            core.toast("OATH application reset. All accounts were deleted.")
        }
    }
}

private const val FAV_KEY = "favorites"

/** Favorites follow the account's issuer and name, which is how OATH identifies it on the key. */
internal fun favoriteKey(deviceId: String, issuer: String?, name: String) = "$deviceId/${issuer.orEmpty()}:$name"
internal fun favoriteKey(deviceId: String, entry: OathEntry) = favoriteKey(deviceId, entry.issuer, entry.name)
