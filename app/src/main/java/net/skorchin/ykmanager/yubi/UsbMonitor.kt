package net.skorchin.ykmanager.yubi

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * What Android itself sees on USB: attached devices, access grants and attach/detach
 * broadcasts, plus the USB event log shown in Settings → USB → USB status.
 *
 * It never opens the key; YubiKit does that in [YubiKeyCore]. Split out of YubiKeyCore so the
 * discovery and routing code there reads as decisions, with the Android plumbing kept here.
 */
class UsbMonitor(app: Application) {

    private val usbManager: UsbManager? = app.getSystemService(UsbManager::class.java)

    val log = UsbEventLog(capacity = 50) {
        java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
    }

    /** Record a USB decision or event for the USB status card (no key data). */
    fun log(msg: String) = log.add(msg)

    /** Called for every attach broadcast and for an app launch caused by plugging in a key. */
    var onAttached: ((UsbDevice?) -> Unit)? = null

    /** Called when a key that was just plugged in is still listed shortly afterwards. */
    var onStillListed: (() -> Unit)? = null

    /** Used by the post-attach checks to report whether YubiKit has handed the key over. */
    var handedOver: () -> Boolean = { false }

    private val handler = Handler(Looper.getMainLooper())

    init {
        // System attach/detach broadcasts, logged so USB status shows exactly when Android connects and drops the key.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val d = IntentCompat.getParcelableExtra(i, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                when (i.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> { log("Android: device attached ${describe(d)}"); watchAfterAttach(d) }
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> log("Android: device detached " + (d?.let { "%04x:%04x".format(it.vendorId, it.productId) } ?: ""))
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { log("could not watch USB attach/detach: ${it.javaClass.simpleName}") }
    }

    /** The first attached Yubico device, opened or not. */
    private fun yubicoDevice(): UsbDevice? = runCatching {
        usbManager?.deviceList?.values?.firstOrNull { it.vendorId == YubiKeyCore.YUBICO_VENDOR_ID }
    }.getOrNull()

    /** True when a Yubico USB device is attached to the phone, whether or not it has been opened. */
    fun yubiKeyPluggedIn(): Boolean = yubicoDevice() != null

    /** Android's access grant for the attached YubiKey: null when none is attached. */
    fun yubiKeyAccess(): Boolean? = yubicoDevice()?.let { d -> runCatching { usbManager?.hasPermission(d) }.getOrNull() ?: false }

    /** Log, now and shortly after, whether Android still lists the key (shows drops right after plug-in). */
    fun watchAfterAttach(d: UsbDevice?) {
        if (d == null) return
        for (delay in longArrayOf(1_000, 3_000)) handler.postDelayed({
            val listed = isListed(d)
            log("${delay / 1000} s after plug-in: Android ${if (listed == true) "still lists the key" else "no longer lists the key"}, handed to the app: ${handedOver()}")
            if (listed == true) onStillListed?.invoke()
        }, delay)
    }

    private fun isListed(d: UsbDevice): Boolean? =
        runCatching { usbManager?.deviceList?.values?.any { it.deviceName == d.deviceName } }.getOrNull()

    /** One-line description of a USB device for the event log (IDs only, no key data). */
    fun describe(d: UsbDevice?): String {
        if (d == null) return "no device in the intent"
        val access = runCatching { usbManager?.hasPermission(d) }.getOrNull()
        return "%04x:%04x, %d interfaces, access %s, listed by Android %s".format(
            d.vendorId, d.productId, d.interfaceCount, accessText(access),
            when (isListed(d)) { true -> "yes"; false -> "NO"; null -> "unknown" })
    }

    /** The Android and attached-device part of the USB status text. */
    fun appendDevices(sb: StringBuilder) = with(sb) {
        val um = usbManager
        val devices = runCatching { um?.deviceList?.values?.toList() }.getOrNull()
        appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        appendLine("USB host support: ${if (um == null) "no USB service" else "yes"}")
        if (devices == null) appendLine("Attached USB devices: could not be read")
        else if (devices.isEmpty()) appendLine("Attached USB devices: none")
        else devices.forEach { d ->
            val yubico = d.vendorId == YubiKeyCore.YUBICO_VENDOR_ID
            val access = runCatching { um!!.hasPermission(d) }.getOrNull()
            appendLine("Device %04x:%04x%s, %d interfaces, access %s".format(
                d.vendorId, d.productId, if (yubico) " (Yubico)" else "", d.interfaceCount, accessText(access)))
            runCatching {
                appendLine("  interfaces: " + (0 until d.interfaceCount).joinToString(", ") { i ->
                    val f = d.getInterface(i)
                    "#${f.id} class %02x/%02x, %d endpoints".format(f.interfaceClass, f.interfaceSubclass, f.endpointCount)
                })
            }
        }
    }

    private fun accessText(access: Boolean?) = when (access) { true -> "granted"; false -> "NOT granted"; null -> "unknown" }
}
