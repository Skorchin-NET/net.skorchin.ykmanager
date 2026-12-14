package net.skorchin.ykmanager

import android.content.Intent
import android.hardware.usb.UsbManager
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.widget.Toast
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import net.skorchin.ykmanager.ui.AppRoot
import net.skorchin.ykmanager.ui.theme.YkManagerTheme
import net.skorchin.ykmanager.yubi.AppViewModel

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        net.skorchin.ykmanager.yubi.DiagLog.init(applicationContext)
        super.onCreate(savedInstanceState)
        vm.core.startUsbDiscovery()
        // Keep the passkey provider's list of trusted browsers current (at most once a day).
        Thread { net.skorchin.ykmanager.passkey.CallerVerifier.refreshAllowlistIfStale(applicationContext) }.start()
        setContent {
            YkManagerTheme {
                AppRoot(vm)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Keep the display on while a YubiKey is plugged in and the app is in front: on
                // Samsung (Block USB connections while locked) and with Advanced Protection, the
                // screen locking cuts the key off USB until it is plugged in again.
                vm.core.usbConnected.collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The tap arrived while another app was in front and the setting is "copy":
                // confirm with a system toast and go back to where the user was.
                vm.copiedInBackground.collect { msg ->
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                    moveTaskToBack(true)
                }
            }
        }
        handleNfcIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNfcIntent(intent)
        handleUsbIntent(intent)
    }

    /**
     * Android opened (or brought forward) the app because a YubiKey was plugged in. USB
     * discovery picks the key up; if a passkey prompt is using it over another app, step
     * back so that prompt stays in front.
     */
    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        intent.action = null // handle once
        vm.core.onUsbAttachIntent(IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java))
        if (net.skorchin.ykmanager.passkey.PasskeyPromptState.active) moveTaskToBack(true)
    }

    /**
     * Fallback for taps the system dispatched as an NDEF/tag intent (the
     * manifest registers the YubiKey's NDEF URL). Normally reader mode
     * delivers taps directly; this catches the cases where Android handed
     * the tag to the system instead, so the user lands in the app with the
     * tap treated like any other scan.
     */
    @Suppress("DEPRECATION") // ACTION_TAG_DISCOVERED is still dispatched by the system as a fallback
    private fun handleNfcIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != NfcAdapter.ACTION_NDEF_DISCOVERED && action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            action != NfcAdapter.ACTION_TAG_DISCOVERED) return
        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java) ?: return
        // The text-record filter also matches ordinary NFC stickers; a YubiKey is always ISO-DEP.
        if (IsoDep::class.java.name !in tag.techList) { intent.action = null; return }
        val ndef = IntentCompat.getParcelableArrayExtra(intent, NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
            ?.firstOrNull()?.let { (it as? NdefMessage)?.toByteArray() }
        intent.action = null // handle once
        vm.core.onNfcIntentTag(tag, ndef)
    }

    override fun onResume() {
        super.onResume()
        vm.core.startNfcDiscovery(this)
        // Pick up a YubiKey that is already plugged in (for example when Android just opened
        // the app because the key was connected) if USB discovery has not reported it.
        vm.core.rescanUsb()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Make sure reader mode is held whenever the app is in front, but never restart it
        // while it is already active: restarting re-polls the field and a key still on the
        // phone would be read by the system (and its NDEF link opened) in the gap.
        if (hasFocus) vm.core.ensureNfcDiscovery(this)
    }

    override fun onPause() {
        vm.core.stopNfcDiscovery(this)
        super.onPause()
    }
}
