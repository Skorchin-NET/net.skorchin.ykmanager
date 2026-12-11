package net.skorchin.ykmanager.yubi

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter

/**
 * Backstop for NFC reader mode. While the app is in front, route every tag the system would
 * otherwise dispatch (NDEF link, tech or tag intents) to this activity, so a tap can never open
 * the browser, Secure Folder or another NFC app even if Android or the phone maker drops reader
 * mode for a moment. MainActivity.handleNfcIntent treats such an intent like any other tap.
 */
internal object NfcForegroundDispatch {
    private const val REQUEST_CODE = 0x4E46

    /** Returns true when dispatch was enabled; [onError] gets the failure otherwise. */
    fun enable(activity: Activity, onError: (Throwable) -> Unit): Boolean = runCatching {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        val intent = Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pi = PendingIntent.getActivity(activity, REQUEST_CODE, intent, flags)
        adapter.enableForegroundDispatch(activity, pi, null, null)
        true
    }.getOrElse { onError(it); false }

    fun disable(activity: Activity) {
        runCatching { NfcAdapter.getDefaultAdapter(activity)?.disableForegroundDispatch(activity) }
    }
}
