package net.skorchin.ykmanager.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.skorchin.ykmanager.yubi.AppViewModel
import net.skorchin.ykmanager.yubi.OtpFeature
import net.skorchin.ykmanager.yubi.Passkey
import net.skorchin.ykmanager.yubi.PasskeyInfo
import com.yubico.yubikit.openpgp.KeyRef
import com.yubico.yubikit.openpgp.Uif

// ----------------------------------------------------------------------
// Passkeys (FIDO2)
// ----------------------------------------------------------------------

private enum class FidoDialog { SET_PIN, CHANGE_PIN, UNLOCK, ALWAYS_UV, PIN_POLICY, ENTERPRISE }

@Composable
fun PasskeysScreen(vm: AppViewModel) {
    val st by vm.fido.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<FidoDialog?>(null) }
    var toDelete by remember { mutableStateOf<Passkey?>(null) }
    var selected by remember { mutableStateOf<Passkey?>(null) }

    ScreenColumn {
        PasskeyProviderCard()
        if (!st.loaded) {
            NeedsKey("FIDO2 information") { vm.core.refreshNow() }
            return@ScreenColumn
        }
        SectionCard {
            SectionTitle("FIDO2 / passkeys")
            Spacer(Modifier.height(4.dp))
            InfoRow("Versions", st.versions.joinToString())
            st.aaguid?.let { InfoRow("AAGUID", it) }
            InfoRow("PIN", if (st.pinSet) "set" else "not set")
            RetriesMeter("FIDO2 PIN", st.pinRetries, 8,
                "passkeys can't be used until FIDO is reset, which deletes every passkey on the key.")
            InfoRow("Min PIN length", st.minPinLength.toString())
            st.alwaysUv?.let { InfoRow("Always require UV", if (it) "on" else "off") }
            st.existingCount?.let { InfoRow("Passkeys stored", it.toString()) }
            st.remainingCredentials?.let { InfoRow("Free passkey slots", it.toString()) }
            if (st.forcePinChange) Text("The key requires you to change the PIN before use.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            val c = st.ctap23
            c.maxPinLength?.let { InfoRow("Max PIN length", it.toString()) }
            c.pinComplexityPolicy?.let { InfoRow("PIN complexity policy", if (it) "enforced" else "off") }
            c.pinComplexityPolicyUrl?.let { InfoRow("PIN rules", it) }
            c.uvCountSinceLastPinEntry?.let { InfoRow("Fingerprint uses since last PIN", it.toString()) }
            if (c.longTouchForReset) InfoRow("Reset", "needs a long touch (about 10 s)")
            if (c.transportsForReset.isNotEmpty()) InfoRow("Reset allowed over", c.transportsForReset.joinToString { it.uppercase() })
            if (c.attestationFormats.isNotEmpty()) InfoRow("Attestation formats", c.attestationFormats.joinToString())
            st.enterpriseAttestation?.let { InfoRow("Enterprise attestation", if (it) "on" else "off") }
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                if (!st.pinSet) SmallButton("Set PIN") { dialog = FidoDialog.SET_PIN }
                else SmallButton("Change PIN") { dialog = FidoDialog.CHANGE_PIN }
            }
        }

        if (st.configSupported) SectionCard {
            SectionTitle("Security settings")
            Spacer(Modifier.height(4.dp))
            InfoRow("Always require UV", if (st.alwaysUv == true) "on" else "off")
            InfoRow("Minimum PIN length", st.minPinLength.toString())
            InfoRow("Force PIN change", if (st.forcePinChange) "pending" else "off")
            if (!st.pinSet) Hint("Set a FIDO2 PIN to change these settings.")
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                SmallButton(if (st.alwaysUv == true) "Turn off Always UV" else "Turn on Always UV", enabled = st.pinSet) {
                    dialog = FidoDialog.ALWAYS_UV
                }
                SmallButton("PIN policy", enabled = st.pinSet) { dialog = FidoDialog.PIN_POLICY }
                if (st.enterpriseAttestation == false) {
                    SmallButton("Enterprise attestation", enabled = st.pinSet) { dialog = FidoDialog.ENTERPRISE }
                }
            }
        }

        SectionTitle("Passkeys")
        when {
            !st.credMgmtSupported -> Hint("This key does not support listing passkeys (firmware 5.2 or newer is needed).")
            !st.pinSet -> Hint("Set a PIN to manage passkeys. Passkeys stored on the key require one.")
            st.passkeys == null -> SectionCard {
                Hint("Enter your FIDO2 PIN to list the passkeys stored on this key.")
                Spacer(Modifier.height(8.dp))
                SmallButton("Unlock with PIN") { dialog = FidoDialog.UNLOCK }
            }
            st.passkeys!!.isEmpty() -> Hint("No passkeys are stored on this key.")
            else -> {
                if (st.listedWithoutPin) Hint("Listed with the read-only access stored on this phone. Deleting a passkey still needs the PIN.")
                Hint("Tap a passkey to see everything the key stores about it.")
                st.passkeys!!.sortedBy { it.rpId }.forEach { p ->
                    Card(onClick = { selected = p }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.rpId, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(listOfNotNull(p.displayName?.takeIf { it != p.userName }, p.userName).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall)
                                Text(passkeySummary(p), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { selected = p }) { Icon(Icons.Filled.Info, "Details") }
                            IconButton(onClick = { toDelete = p }) { Icon(Icons.Filled.Delete, "Delete") }
                        }
                    }
                }
                ButtonRow {
                    SmallButton("Lock") { vm.fido.lock() }
                    if (st.pcmrStored) SmallButton("Forget read-only access") { vm.fido.forgetReadOnly() }
                }
            }
        }
    }

    when (dialog) {
        FidoDialog.SET_PIN -> FormDialog(
            "Set FIDO2 PIN",
            listOf(Field.Text("new", "New PIN", secret = true, pin = true), Field.Text("rep", "Repeat PIN", secret = true, pin = true)),
            "Set", onDismiss = { dialog = null },
        ) { v -> requireMatch(v, "new", "rep", st.minPinLength) ?: run { vm.fido.setPin(v.chars("new")); null } }

        FidoDialog.CHANGE_PIN -> FormDialog(
            "Change FIDO2 PIN",
            listOf(
                Field.Text("cur", "Current PIN", secret = true, pin = true),
                Field.Text("new", "New PIN", secret = true, pin = true),
                Field.Text("rep", "Repeat PIN", secret = true, pin = true),
            ),
            "Change", onDismiss = { dialog = null },
        ) { v -> requireMatch(v, "new", "rep", st.minPinLength) ?: run { vm.fido.changePin(v.chars("cur"), v.chars("new")); null } }

        FidoDialog.UNLOCK -> FormDialog(
            "Unlock passkeys",
            listOfNotNull(
                Field.Text("pin", "FIDO2 PIN", secret = true, pin = true, supporting = retriesWarning(st.pinRetries)),
                if (st.pcmrSupported) Field.Check("ro", "List passkeys on this key without the PIN next time", false) else null,
                if (st.pcmrSupported) Field.Note("Stores a read-only token from the key on this phone (encrypted, never the PIN). " +
                    "It can only list passkeys: it can't sign in, delete or change anything, and the key cancels it when the PIN changes or FIDO is reset.") else null,
            ),
            "Unlock", onDismiss = { dialog = null },
        ) { v -> vm.fido.unlock(v.chars("pin"), st.pcmrSupported && v.check("ro")); null }

        FidoDialog.ENTERPRISE -> FormDialog(
            "Turn on enterprise attestation?",
            listOf(
                Field.Note("Lets the websites your organization registered with Yubico (an Enterprise Edition key can hold up to 16) " +
                    "identify this exact key when you create a passkey. Other websites are not affected. " +
                    "Only a FIDO reset, which deletes every passkey, turns it off again."),
                Field.Text("pin", "FIDO2 PIN", secret = true, pin = true),
            ),
            "Turn on", onDismiss = { dialog = null },
        ) { v ->
            if (v.text("pin").isEmpty()) return@FormDialog "Enter the PIN"
            vm.fido.enableEnterpriseAttestation(v.chars("pin")); null
        }

        FidoDialog.ALWAYS_UV -> {
            val enable = st.alwaysUv != true
            FormDialog(
                if (enable) "Turn on Always UV?" else "Turn off Always UV?",
                listOf(
                    Field.Note(
                        if (enable) "Every FIDO sign-in, including security-key (U2F) use, will require the PIN or a fingerprint. " +
                            "Some older services that only support U2F may stop working."
                        else "Websites can again choose whether to ask for the PIN."
                    ),
                    Field.Text("pin", "FIDO2 PIN", secret = true, pin = true),
                ),
                if (enable) "Turn on" else "Turn off", onDismiss = { dialog = null },
            ) { v ->
                if (v.text("pin").isEmpty()) return@FormDialog "Enter the PIN"
                vm.fido.setAlwaysUv(v.chars("pin"), enable); null
            }
        }

        FidoDialog.PIN_POLICY -> FormDialog(
            "FIDO2 PIN policy",
            listOfNotNull(
                Field.Note("The minimum PIN length can only be raised. Only a FIDO reset lowers it again."),
                Field.Text("min", "Minimum PIN length (currently ${st.minPinLength})", st.minPinLength.toString(), numeric = true),
                if (st.maxMinPinRpIds > 0) Field.Text("rp", "Websites allowed to read it (optional)",
                    supporting = "Comma-separated RP IDs, e.g. login.example.com (max ${st.maxMinPinRpIds})") else null,
                Field.Check("force", "Require a PIN change before next use", st.forcePinChange),
                Field.Text("pin", "Current FIDO2 PIN", secret = true, pin = true),
            ),
            "Apply", onDismiss = { dialog = null },
        ) { v ->
            val min = v.int("min", -1)
            if (min < st.minPinLength || min > 63) return@FormDialog "Minimum length must be ${st.minPinLength}–63"
            if (v.text("pin").isEmpty()) return@FormDialog "Enter the PIN"
            val rps = v.text("rp").split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (min == st.minPinLength && rps.isEmpty() && !v.check("force")) return@FormDialog "Nothing to change"
            vm.fido.setPinPolicy(v.chars("pin"), min.takeIf { it != st.minPinLength }, rps, v.check("force")); null
        }

        null -> Unit
    }
    selected?.let { p ->
        PasskeyDetailsDialog(p, onDelete = { toDelete = p }, onDismiss = { selected = null })
    }
    toDelete?.let { p ->
        if (st.listedWithoutPin) FormDialog(
            "Delete passkey?",
            listOf(
                Field.Note("The passkey for ${p.rpId} (${p.userName}) will be permanently deleted. You won't be able to sign in with it anymore."),
                Field.Text("pin", "FIDO2 PIN", secret = true, pin = true),
            ),
            "Delete", onDismiss = { toDelete = null },
        ) { v ->
            if (v.text("pin").isEmpty()) return@FormDialog "Enter the PIN"
            vm.fido.delete(p, v.chars("pin")); null
        } else ConfirmDialog("Delete passkey?",
            "The passkey for ${p.rpId} (${p.userName}) will be permanently deleted. You won't be able to sign in with it anymore.",
            "Delete", onDismiss = { toDelete = null }) { vm.fido.delete(p) }
    }
}

/** One-line summary under each passkey: algorithm, protection level, large blob. */
private fun passkeySummary(p: Passkey): String {
    val alg = (p.details.publicKey[3] as? Number)?.toInt()
    val parts = mutableListOf(PasskeyInfo.algorithmName(alg).substringBefore(" ("))
    p.details.credProtect?.let { parts += "credProtect $it" }
    if (p.details.hasLargeBlobKey) parts += "large blob"
    return parts.joinToString(" · ")
}

// ----------------------------------------------------------------------
// OpenPGP
// ----------------------------------------------------------------------

private enum class PgpDialog { USER_PIN, ADMIN_PIN, RESET_CODE, UNBLOCK_RC, UNBLOCK_ADMIN, RETRIES }

internal fun keyRefName(r: KeyRef) = when (r) {
    KeyRef.SIG -> "Signature"
    KeyRef.DEC -> "Encryption"
    KeyRef.AUT -> "Authentication"
    KeyRef.ATT -> "Attestation"
}

internal fun uifName(u: Uif?) = when (u) {
    null -> "not supported"
    Uif.OFF -> "off"
    Uif.ON -> "on"
    Uif.FIXED -> "on (fixed)"
    Uif.CACHED -> "cached"
    Uif.CACHED_FIXED -> "cached (fixed)"
}

@Composable
fun OpenPgpScreen(vm: AppViewModel) {
    val st by vm.pgp.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<PgpDialog?>(null) }
    var touchFor by remember { mutableStateOf<KeyRef?>(null) }

    ScreenColumn {
        if (!st.loaded) {
            NeedsKey("OpenPGP information") { vm.core.refreshNow() }
            return@ScreenColumn
        }
        SectionCard {
            SectionTitle("OpenPGP application")
            Spacer(Modifier.height(4.dp))
            st.version?.let { InfoRow("Version", it.toString()) }
            RetriesMeter("User PIN", st.userAttempts, null, "the user PIN is blocked; unblock it with the admin PIN or reset code.")
            if ((st.resetAttempts ?: 0) > 0) RetriesMeter("Reset code", st.resetAttempts, null, "the reset code is blocked.")
            RetriesMeter("Admin PIN", st.adminAttempts, null, "OpenPGP can only be recovered by resetting it, which deletes its keys.")
            st.signatureCounter?.let { InfoRow("Signatures made", it.toString()) }
            st.signaturePinPolicy?.let { InfoRow("Signature PIN", if (it == "once") "once per session" else "every signature") }
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                SmallButton("Change PIN") { dialog = PgpDialog.USER_PIN }
                SmallButton("Change admin PIN") { dialog = PgpDialog.ADMIN_PIN }
                SmallButton("Set reset code") { dialog = PgpDialog.RESET_CODE }
                SmallButton("Unblock PIN (reset code)") { dialog = PgpDialog.UNBLOCK_RC }
                SmallButton("Unblock PIN (admin)") { dialog = PgpDialog.UNBLOCK_ADMIN }
                SmallButton("Retry counts") { dialog = PgpDialog.RETRIES }
            }
        }
        SectionTitle("Keys")
        st.keys.forEach { k ->
            SectionCard {
                Text(keyRefName(k.ref), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                k.algorithm?.let { InfoRow("Algorithm", it) }
                if (k.fingerprint == null) InfoRow("Status", "empty")
                else {
                    InfoRow("Fingerprint", k.fingerprint.chunked(4).joinToString(" "))
                    k.created?.let { InfoRow("Created", OtpFeature.formatTime(it)) }
                    k.status?.let { InfoRow("Origin", it.replace('_', ' ')) }
                }
                InfoRow("Touch", uifName(k.touch))
                if (k.touch != null && k.touch != Uif.FIXED && k.touch != Uif.CACHED_FIXED) {
                    Spacer(Modifier.height(6.dp))
                    SmallButton("Change touch policy") { touchFor = k.ref }
                }
            }
        }
        Hint("Key generation and import for OpenPGP are best done with GnuPG on a computer; this app manages PINs and policies.")
    }

    val pinFields = { cur: String, new: String ->
        listOf(Field.Text("cur", cur, secret = true, pin = true), Field.Text("new", new, secret = true, pin = true),
            Field.Text("rep", "Repeat", secret = true, pin = true))
    }
    when (dialog) {
        PgpDialog.USER_PIN -> FormDialog("Change PIN", pinFields("Current PIN", "New PIN (6+)"), "Change",
            onDismiss = { dialog = null }) { v ->
            requireMatch(v, "new", "rep", 6) ?: run { vm.pgp.changeUserPin(v.chars("cur"), v.chars("new")); null }
        }
        PgpDialog.ADMIN_PIN -> FormDialog("Change admin PIN", pinFields("Current admin PIN", "New admin PIN (8+)"), "Change",
            onDismiss = { dialog = null }) { v ->
            requireMatch(v, "new", "rep", 8) ?: run { vm.pgp.changeAdminPin(v.chars("cur"), v.chars("new")); null }
        }
        PgpDialog.RESET_CODE -> FormDialog("Set reset code", pinFields("Admin PIN", "New reset code (8+)"), "Set",
            onDismiss = { dialog = null }) { v ->
            requireMatch(v, "new", "rep", 8) ?: run { vm.pgp.setResetCode(v.chars("cur"), v.chars("new")); null }
        }
        PgpDialog.UNBLOCK_RC -> FormDialog("Unblock PIN", pinFields("Reset code", "New PIN (6+)"), "Unblock",
            onDismiss = { dialog = null }) { v ->
            requireMatch(v, "new", "rep", 6) ?: run { vm.pgp.unblockWithResetCode(v.chars("cur"), v.chars("new")); null }
        }
        PgpDialog.UNBLOCK_ADMIN -> FormDialog("Unblock PIN", pinFields("Admin PIN", "New PIN (6+)"), "Unblock",
            onDismiss = { dialog = null }) { v ->
            requireMatch(v, "new", "rep", 6) ?: run { vm.pgp.unblockWithAdmin(v.chars("cur"), v.chars("new")); null }
        }
        PgpDialog.RETRIES -> FormDialog(
            "PIN retry counts",
            listOf(
                Field.Note("Changing retry counts resets all PINs to their defaults (PIN 123456, admin 12345678) and removes the reset code."),
                Field.Text("admin", "Admin PIN", secret = true, pin = true),
                Field.Text("u", "User PIN retries", "3", numeric = true),
                Field.Text("r", "Reset code retries", "0", numeric = true),
                Field.Text("a", "Admin PIN retries", "3", numeric = true),
            ),
            "Set", destructive = true, onDismiss = { dialog = null },
        ) { v ->
            val u = v.int("u", -1); val r = v.int("r", -1); val a = v.int("a", -1)
            if (u !in 1..99 || r !in 0..99 || a !in 1..99) return@FormDialog "Retries must be 1–99 (reset code 0–99)"
            vm.pgp.setRetries(v.chars("admin"), u, r, a); null
        }
        null -> Unit
    }

    touchFor?.let { ref ->
        val options = listOf(Uif.OFF, Uif.ON, Uif.CACHED, Uif.FIXED, Uif.CACHED_FIXED)
        FormDialog(
            "Touch policy: ${keyRefName(ref)}",
            listOf(
                Field.Choice("p", "Policy", options.map { uifName(it) }),
                Field.Note("\"Fixed\" policies can never be changed again without resetting OpenPGP."),
                Field.Text("admin", "Admin PIN", secret = true, pin = true),
            ),
            "Apply", onDismiss = { touchFor = null },
        ) { v -> vm.pgp.setTouch(v.chars("admin"), ref, options[v.choice("p")]); null }
    }
}
