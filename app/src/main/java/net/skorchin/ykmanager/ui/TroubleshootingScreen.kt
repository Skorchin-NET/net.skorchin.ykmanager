package net.skorchin.ykmanager.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import net.skorchin.ykmanager.yubi.AppViewModel

/** USB, NFC and phone-setting help, plus the live USB status, kept out of Settings. */
@Composable
fun TroubleshootingScreen(vm: AppViewModel) {
    val context = LocalContext.current
    fun open(action: String) {
        runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { vm.core.toast("Couldn't open that settings page on this phone") }
    }
    ScreenColumn {
        SectionTitle("Phone blocks the security key on USB")
        SectionCard {
            Text("If USB status below shows \"Attached USB devices: none\" with the key plugged in, the phone is not passing it on.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Hint("• Samsung Auto Blocker: Maximum restrictions (One UI 9) cuts USB connections entirely. Settings → Security and privacy → Auto Blocker.")
            Hint("• Block USB connections while locked (Samsung, on by default): Settings → Security and privacy → More security settings. The key drops when the screen locks and stays off until replugged; FobHelm keeps the screen on while a key is plugged in.")
            Hint("• Android Advanced Protection (USB protection): new USB devices are charge-only while the phone is locked.")
            Hint("• Check the key's light comes on when plugged in. No light: reseat it, flip it, or remove any adapter.")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { open(Settings.ACTION_SECURITY_SETTINGS) }) { Text("Open security settings") }
        }
        SectionTitle("NFC")
        SectionCard {
            Hint("Hold the key flat against the middle of the back of the phone, near the camera on most phones, and keep it there until the app confirms. Thick or metal cases can block NFC.")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { open(Settings.ACTION_NFC_SETTINGS) }) { Text("Open NFC settings") }
        }
        UsbStatusCard(vm)
    }
}
