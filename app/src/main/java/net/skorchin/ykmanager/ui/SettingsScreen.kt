package net.skorchin.ykmanager.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.skorchin.ykmanager.yubi.AppViewModel
import net.skorchin.ykmanager.yubi.NfcTapAction
import net.skorchin.ykmanager.yubi.OtpOutputSettings
import net.skorchin.ykmanager.yubi.OtpPacing
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.delay
import android.content.Intent
import android.net.Uri
import android.provider.Settings

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val tap by vm.settings.nfcTapAction.collectAsStateWithLifecycle()
    val copyOnShow by vm.settings.copyOnShow.collectAsStateWithLifecycle()
    val nfcAvailable by vm.core.nfcAvailable.collectAsStateWithLifecycle()
    val out by vm.settings.otpOutput.collectAsStateWithLifecycle()
    val openOnUsb by vm.settings.openOnUsb.collectAsStateWithLifecycle()
    val context = LocalContext.current

    ScreenColumn {
        SectionTitle("USB")
        SectionCard {
            CheckRow(
                "Open YK Manager when a YubiKey is plugged in",
                openOnUsb,
                "Android asks which app to open for the key. Tick \"Always open YK Manager when YubiKey is " +
                    "connected\" and tap OK to make YK Manager the default: it then opens straight away, " +
                    "with USB access granted, every time a YubiKey is connected.",
            ) { vm.settings.setOpenOnUsb(it) }
            Spacer(Modifier.height(8.dp))
            Hint(
                "If another app (for example Yubico Authenticator) was chosen as the default, or you want to " +
                    "be asked again, clear the default: App info → Open by default → Clear default preferences, " +
                    "then plug the key in again."
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }) { Text("Open App info") }
        }
        SectionCard {
            Text("Key drops off USB when the screen locks?", style = MaterialTheme.typography.labelLarge)
            Hint(
                "Samsung phones (Block USB connections while locked, on by default) and Android's Advanced Protection " +
                    "cut USB keyboard-type devices, which a YubiKey is, when the screen locks. The key then stays off " +
                    "until it is plugged in again. YK Manager keeps the screen on while a key is plugged in and the app " +
                    "is open. To stop the drops entirely: Settings → Security and privacy → More security settings → " +
                    "Block USB connections while locked (turning it off lowers protection against USB attacks on a locked phone)."
            )
        }
        UsbStatusCard(vm)
        RememberedPasswordsCard(vm)
        SectionTitle("NFC tap")
        SectionCard {
            Text(
                "What happens when you tap a YubiKey while the app is open and no action is waiting for it. " +
                    "Actions you start in the app (unlocking, writing, deleting) always take priority.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (nfcAvailable == false) {
                Spacer(Modifier.height(8.dp))
                Hint("NFC is not available or is turned off on this phone.")
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            NfcTapAction.entries.forEach { a ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.settings.setNfcTapAction(a) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = tap == a, onClick = { vm.settings.setNfcTapAction(a) })
                    Spacer(Modifier.width(4.dp))
                    Column(Modifier.fillMaxWidth()) {
                        Text(a.label, style = MaterialTheme.typography.bodyLarge)
                        Text(a.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (tap == NfcTapAction.SHOW_OTP) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { vm.settings.setCopyOnShow(!copyOnShow) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = copyOnShow, onCheckedChange = { vm.settings.setCopyOnShow(it) })
                    Text("Also copy the one-time password to the clipboard")
                }
            }
            Spacer(Modifier.height(8.dp))
            Hint(
                "The NDEF record is what the key sends to a phone that just reads it as a tag: by default a " +
                    "my.yubico.com link carrying a Yubico OTP from the slot chosen under OTP slots → NFC (NDEF) output. " +
                    "Reading it makes the key generate a new one-time password each time."
            )
        }
        OtpOutputSection(out) { vm.settings.setOtpOutput(it) }
        FactoryResetSection(vm)
    }
}

/**
 * The Settings tab of the Windows YubiKey Personalization Tool: output characters, delays,
 * speed throttling, keyboard options, serial number visibility and update permission.
 */
@Composable
private fun OtpOutputSection(out: OtpOutputSettings, set: (OtpOutputSettings) -> Unit) {
    SectionTitle("OTP output")
    SectionCard {
        Text(
            "Used whenever this app programs a Yubico OTP, OATH-HOTP or static password slot, and when you " +
                "add a slot step to a recipe. Existing slots keep their settings until you use Update settings " +
                "on the OTP slots screen.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text("Output", style = MaterialTheme.typography.labelLarge)
        Text(out.outputPattern(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text("HOTP and static passwords have no public ID part; their tab/delay \"after first part\" options still apply.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SubHeading("Output characters")
        CheckRow("Tab before the output", out.tabFirst) { set(out.copy(tabFirst = it)) }
        CheckRow("Tab after the first part (public ID)", out.tabAfterFirst) { set(out.copy(tabAfterFirst = it)) }
        CheckRow("Tab after the OTP / password", out.tabAfterSecond) { set(out.copy(tabAfterSecond = it)) }
        CheckRow("Enter at the end", out.appendEnter) { set(out.copy(appendEnter = it)) }

        SubHeading("Output speed")
        CheckRow("0.5 s pause after the first part", out.delayAfterFirst) { set(out.copy(delayAfterFirst = it)) }
        CheckRow("0.5 s pause after the OTP / password", out.delayAfterSecond) { set(out.copy(delayAfterSecond = it)) }
        OtpPacing.entries.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clickable { set(out.copy(pacing = p)) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = out.pacing == p, onClick = { set(out.copy(pacing = p)) })
                Spacer(Modifier.width(4.dp))
                Text(p.label, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Hint("Slow the typing down if a computer, remote desktop session or KVM drops characters.")

        SubHeading("Keyboard")
        CheckRow("Use the numeric keypad for digits", out.numericKeypad,
            "Sends digits as keypad keys, which some keyboard layouts need (firmware 2.3+)") { set(out.copy(numericKeypad = it)) }
        CheckRow("Fast trigger", out.fastTrigger,
            "When only slot 1 is programmed, output starts on touch without waiting to see if it is a long press (firmware 2.3+)") { set(out.copy(fastTrigger = it)) }
        CheckRow("Send reference string first (Yubico OTP)", out.sendReference,
            "Types \"0123456789abcdef\" before the OTP, for checking keyboard mapping") { set(out.copy(sendReference = it)) }

        SubHeading("Serial number visibility")
        CheckRow("Typed when the button is held at insertion", out.serialButton,
            "Hold the touch area while plugging in the key to type its serial number (firmware 2.2+)") { set(out.copy(serialButton = it)) }
        CheckRow("In the USB descriptor", out.serialUsb, "Shows the serial number to the computer's USB stack (firmware 2.2+)") { set(out.copy(serialUsb = it)) }
        CheckRow("Readable by apps (API)", out.serialApi, "Lets apps such as this one read the serial number") { set(out.copy(serialApi = it)) }

        SubHeading("Device")
        CheckRow("Invert LED", out.invertLed, "LED is off when idle instead of on (firmware 2.4+)") { set(out.copy(invertLed = it)) }
        CheckRow("Allow update", out.allowUpdate,
            "Lets these settings be changed later without reprogramming the credential. Turning it off locks them.") { set(out.copy(allowUpdate = it)) }

        Spacer(Modifier.height(8.dp))
        Hint("Options the key's firmware does not support make programming fail with an explanation. " +
            "These flags cannot be read back from a YubiKey, so this app shows what it last wrote.")
        if (!out.isDefault) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { set(OtpOutputSettings()) }) { Text("Reset to defaults") }
        }
    }
}

@Composable
private fun SubHeading(text: String) {
    HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 4.dp))
    Text(text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun CheckRow(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            help?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Live view of what Android reports on USB and what the app did with it, for troubleshooting. */
@Composable
private fun UsbStatusCard(vm: AppViewModel) {
    val context = LocalContext.current
    fun snapshot() = "Open on plug-in: ${if (vm.settings.openOnUsb.value) "on" else "OFF"} " +
        "(entry point ${if (vm.settings.usbAttachComponentEnabled()) "enabled" else "disabled"})\n" + vm.core.usbStatusText()
    var text by remember { mutableStateOf(snapshot()) }
    LaunchedEffect(Unit) {
        while (true) { text = snapshot(); delay(1000) }
    }
    SectionTitle("USB status")
    SectionCard {
        Hint("Updates every second. With the YubiKey plugged in, a Yubico device with access granted should be listed.")
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedButton(onClick = { vm.core.reconnectUsb() }) { Text("Reconnect USB") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("YK Manager USB status", snapshot()))
                vm.core.toast("USB status copied")
            }) { Text("Copy") }
        }
    }
}

/** Accounts (OATH) passwords remembered on this phone, one per YubiKey, each removable. */
@Composable
private fun RememberedPasswordsCard(vm: AppViewModel) {
    val keys by vm.oath.rememberedKeys.collectAsStateWithLifecycle()
    var confirmAll by remember { mutableStateOf(false) }
    SectionTitle("Remembered Accounts passwords")
    SectionCard {
        Hint(
            "Once you enter a YubiKey's Accounts password, it is remembered on this phone for that key only, " +
                "so its accounts open without asking again. Each is stored as the key's derived access key (never " +
                "the password itself), encrypted with a key held in Android Keystore, and is not backed up."
        )
        Spacer(Modifier.height(8.dp))
        if (keys.isEmpty()) Text("None yet.", style = MaterialTheme.typography.bodyMedium)
        keys.forEach { (id, label) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                SmallButton("Forget") { vm.oath.forgetRemembered(id) }
            }
        }
        if (keys.size > 1) {
            Spacer(Modifier.height(8.dp))
            SmallButton("Forget all") { confirmAll = true }
        }
    }
    if (confirmAll) ConfirmDialog(
        title = "Forget all remembered passwords?",
        text = "Each YubiKey will ask for its Accounts password again the next time it is used.",
        confirmLabel = "Forget all",
        onDismiss = { confirmAll = false },
    ) { confirmAll = false; vm.oath.forgetAllRemembered() }
}
