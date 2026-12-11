package net.skorchin.ykmanager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.skorchin.ykmanager.yubi.AppViewModel
import net.skorchin.ykmanager.yubi.HsmAuthSession
import net.skorchin.ykmanager.yubi.HsmCredentialKind

private sealed interface HsmDialog {
    data class Add(val kind: HsmCredentialKind, val pem: String = "") : HsmDialog
    data class Delete(val label: String) : HsmDialog
    data class ChangePassword(val label: String) : HsmDialog
    data class SetPassword(val label: String) : HsmDialog
    data object ManagementKey : HsmDialog
}

private const val MGMT_HINT = "32 hex characters. Leave empty for the factory default (all zeros)."

private fun mgmtField() = Field.Text("mgmt", "Management key", secret = true, supporting = MGMT_HINT)

/** Credential password checks shared by the dialogs: 1 to 16 bytes, entered twice. */
private fun checkPassword(v: FormValues, key: String = "pw", repeat: String = "rep"): String? {
    val pw = v.text(key)
    if (pw.isEmpty()) return "Enter a credential password"
    if (pw.toByteArray().size > HsmAuthSession.PASSWORD_LEN) return "The credential password can be at most 16 bytes"
    if (pw != v.text(repeat)) return "The passwords don't match"
    return null
}

@Composable
fun HsmAuthScreen(vm: AppViewModel) {
    val st by vm.hsm.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<HsmDialog?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching { context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.US_ASCII) } }.getOrNull()
        if (text.isNullOrBlank()) vm.core.error("Couldn't read that file")
        else dialog = HsmDialog.Add(HsmCredentialKind.IMPORT_EC, text)
    }

    ScreenColumn {
        if (!st.loaded) {
            NeedsKey("YubiHSM Auth credentials") { vm.core.refreshNow() }
            return@ScreenColumn
        }
        SectionCard {
            SectionTitle("YubiHSM Auth")
            Spacer(Modifier.height(4.dp))
            Hint("Stores the keys used to open sessions with a YubiHSM 2, so they never sit on a computer. " +
                "Each credential has its own password, which you enter on the computer when the YubiHSM software asks for it.")
            Spacer(Modifier.height(4.dp))
            st.version?.let { InfoRow("Version", it.toString()) }
            RetriesMeter("Management key", st.managementKeyRetries, null, "YubiHSM Auth can only be recovered by resetting it, which deletes its credentials.")
            InfoRow("Credentials", "${st.credentials.size} of 32")
            Spacer(Modifier.height(8.dp))
            ButtonRow {
                SmallButton("Add from password") { dialog = HsmDialog.Add(HsmCredentialKind.DERIVED) }
                SmallButton("Add AES keys") { dialog = HsmDialog.Add(HsmCredentialKind.SYMMETRIC) }
                if (st.supportsAsymmetric) {
                    SmallButton("Generate EC P-256") { dialog = HsmDialog.Add(HsmCredentialKind.GENERATE_EC) }
                    SmallButton("Import EC P-256") { picker.launch(arrayOf("*/*")) }
                }
                SmallButton("Change management key") { dialog = HsmDialog.ManagementKey }
            }
            if (!st.supportsAsymmetric) Hint("Asymmetric (EC P-256) credentials need firmware 5.6 or newer.")
        }

        SectionTitle("Credentials")
        if (st.credentials.isEmpty()) Hint("No credentials yet.")
        st.credentials.forEach { c ->
            SectionCard {
                Text(c.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                InfoRow("Type", c.algorithm?.label ?: "unknown")
                InfoRow("Touch required", if (c.touchRequired) "yes" else "no")
                RetriesMeter("Password", c.retries, null, "this credential is blocked; delete it and add it again.")
                Spacer(Modifier.height(8.dp))
                ButtonRow {
                    if (c.algorithm == HsmAuthSession.Algorithm.EC_P256 && st.supportsAsymmetric)
                        SmallButton("Save public key") { vm.hsm.exportPublicKey(c.label) }
                    if (st.supportsChangePassword) {
                        SmallButton("Change password") { dialog = HsmDialog.ChangePassword(c.label) }
                        SmallButton("Set password (admin)") { dialog = HsmDialog.SetPassword(c.label) }
                    }
                    SmallButton("Delete") { dialog = HsmDialog.Delete(c.label) }
                }
            }
        }
        if (!st.supportsChangePassword && st.credentials.isNotEmpty())
            Hint("Changing a credential's password needs firmware 5.8 or newer. On older keys, delete the credential and add it again.")
    }

    when (val d = dialog) {
        null -> Unit
        is HsmDialog.Add -> {
            val (title, extra) = when (d.kind) {
                HsmCredentialKind.DERIVED -> "Add credential from password" to listOf(
                    Field.Note("The YubiHSM 2 authentication key is derived from this password the same way the YubiHSM tools do it, " +
                        "so it matches a key created on the HSM with the same password."),
                    Field.Text("derive", "Derivation password", secret = true),
                )
                HsmCredentialKind.SYMMETRIC -> "Add AES-128 credential" to listOf(
                    Field.Text("enc", "Encryption key (K-ENC)", secret = true, supporting = "32 hex characters"),
                    Field.Text("mac", "MAC key (K-MAC)", secret = true, supporting = "32 hex characters"),
                )
                HsmCredentialKind.GENERATE_EC -> "Generate EC P-256 credential" to listOf(
                    Field.Note("The private key is created on the YubiKey and never leaves it. Save the public key afterwards and " +
                        "add it to the YubiHSM 2 as an asymmetric authentication key."),
                )
                HsmCredentialKind.IMPORT_EC -> "Import EC P-256 credential" to listOf(
                    Field.Note("Imports the private key from the file you picked. It must be an unencrypted P-256 key in PEM format."),
                )
            }
            FormDialog(
                title,
                listOf(Field.Text("label", "Label", supporting = "1 to 64 characters, unique on this key")) + extra + listOf(
                    Field.Text("pw", "Credential password", secret = true, supporting = "Up to 16 characters. Asked for each time the credential is used."),
                    Field.Text("rep", "Repeat credential password", secret = true),
                    Field.Check("touch", "Require a touch each time it's used"),
                    mgmtField(),
                ),
                "Add", onDismiss = { dialog = null },
            ) { v ->
                val label = v.text("label").trim()
                if (label.isEmpty()) return@FormDialog "Enter a label"
                if (st.credentials.any { it.label == label }) return@FormDialog "A credential with this label already exists"
                checkPassword(v)?.let { return@FormDialog it }
                if (d.kind == HsmCredentialKind.DERIVED && v.text("derive").isEmpty()) return@FormDialog "Enter the derivation password"
                vm.hsm.addCredential(
                    d.kind, v.text("mgmt"), label, v.chars("pw"), v.check("touch"),
                    derivationPassword = v.chars("derive"), encHex = v.text("enc"), macHex = v.text("mac"), privateKeyPem = d.pem,
                )
                null
            }
        }
        is HsmDialog.Delete -> FormDialog(
            "Delete \"${d.label}\"?",
            listOf(Field.Note("The credential is removed from this key. You can no longer use it to open YubiHSM 2 sessions."), mgmtField()),
            "Delete", destructive = true, onDismiss = { dialog = null },
        ) { v -> vm.hsm.delete(v.text("mgmt"), d.label); null }
        is HsmDialog.ChangePassword -> FormDialog(
            "Change password for \"${d.label}\"",
            listOf(
                Field.Text("cur", "Current password", secret = true),
                Field.Text("pw", "New password", secret = true),
                Field.Text("rep", "Repeat new password", secret = true),
            ),
            "Change", onDismiss = { dialog = null },
        ) { v -> checkPassword(v) ?: run { vm.hsm.changePassword(d.label, v.chars("cur"), v.chars("pw")); null } }
        is HsmDialog.SetPassword -> FormDialog(
            "Set password for \"${d.label}\"",
            listOf(
                Field.Note("Uses the management key instead of the current password, for when it's forgotten or blocked."),
                mgmtField(),
                Field.Text("pw", "New password", secret = true),
                Field.Text("rep", "Repeat new password", secret = true),
            ),
            "Set", onDismiss = { dialog = null },
        ) { v -> checkPassword(v) ?: run { vm.hsm.changePasswordAdmin(v.text("mgmt"), d.label, v.chars("pw")); null } }
        HsmDialog.ManagementKey -> FormDialog(
            "Change management key",
            listOf(
                Field.Text("cur", "Current management key", secret = true, supporting = MGMT_HINT),
                Field.Text("new", "New management key", secret = true, supporting = "32 hex characters"),
                Field.Text("rep", "Repeat new management key", secret = true),
                Field.Note("FobHelm doesn't store the management key. Keep it somewhere safe: without it you can only reset YubiHSM Auth."),
            ),
            "Change", onDismiss = { dialog = null },
        ) { v ->
            val new = v.text("new").filterNot { it.isWhitespace() }
            if (new.length != 32) return@FormDialog "The new management key must be 32 hex characters"
            if (new != v.text("rep").filterNot { it.isWhitespace() }) return@FormDialog "The keys don't match"
            vm.hsm.changeManagementKey(v.text("cur"), new); null
        }
    }
}
