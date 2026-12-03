package net.skorchin.ykmanager

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import net.skorchin.ykmanager.passkey.PasskeyPromptState

/**
 * Receives Android's "YubiKey plugged in" (USB_DEVICE_ATTACHED) launch. Because the
 * manifest registers it for Yubico's vendor ID, Android lists YK Manager as an app
 * for the key, offers "Always open YK Manager when YubiKey is connected", and grants
 * USB access along with that choice, so there is no separate permission prompt.
 *
 * It shows no UI: it brings the main screen forward (YubiKit then picks the key up
 * through its own discovery) and finishes. While a passkey prompt is using the key
 * over another app, it does nothing so that prompt keeps the key and stays in front.
 */
class UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!PasskeyPromptState.active) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        }
        finish()
    }
}
