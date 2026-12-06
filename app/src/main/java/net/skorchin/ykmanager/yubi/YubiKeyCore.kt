package net.skorchin.ykmanager.yubi

import android.app.Activity
import android.app.Application
import com.yubico.yubikit.android.YubiKitManager
import com.yubico.yubikit.android.transport.nfc.NfcConfiguration
import com.yubico.yubikit.android.transport.nfc.NfcNotAvailable
import com.yubico.yubikit.android.transport.nfc.NfcYubiKeyDevice
import com.yubico.yubikit.android.transport.usb.UsbConfiguration
import com.yubico.yubikit.android.transport.usb.UsbYubiKeyDevice
import com.yubico.yubikit.core.Transport
import com.yubico.yubikit.core.UsbPid
import com.yubico.yubikit.core.YubiKeyConnection
import com.yubico.yubikit.core.YubiKeyDevice
import com.yubico.yubikit.core.YubiKeyType
import com.yubico.yubikit.core.application.CommandState
import com.yubico.yubikit.core.fido.FidoConnection
import com.yubico.yubikit.core.otp.OtpConnection
import com.yubico.yubikit.core.smartcard.SmartCardConnection
import com.yubico.yubikit.fido.ctap.Ctap2Session
import com.yubico.yubikit.management.Capability
import com.yubico.yubikit.management.DeviceInfo
import com.yubico.yubikit.management.FormFactor
import com.yubico.yubikit.management.ManagementSession
import com.yubico.yubikit.support.DeviceUtil
import com.yubico.yubikit.yubiotp.ConfigurationState
import com.yubico.yubikit.yubiotp.YubiOtpSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException

/** How the app is currently talking to a YubiKey. */
enum class Link { NONE, USB, NFC }

/** Snapshot of the basic information every screen needs. */
data class KeyInfo(
    val transport: Transport,
    val deviceInfo: DeviceInfo?,
    val otpState: ConfigurationState?,
    val otpVersion: com.yubico.yubikit.core.Version?,
    val serial: Int?,
    /** Product name such as "YubiKey 5C NFC", "YubiKey NEO" or "Security Key NFC". */
    val name: String = "YubiKey",
    val keyType: YubiKeyType? = null,
) {
    val version: com.yubico.yubikit.core.Version? get() = deviceInfo?.version ?: otpVersion

    /** Capabilities the key supports over the transport it is currently connected on. */
    val supportedCapabilities: Int?
        get() = deviceInfo?.let { d ->
            val cur = d.getSupportedCapabilities(transport)
            // Some legacy keys only report one transport; fall back to the other.
            if (cur != 0) cur else d.getSupportedCapabilities(if (transport == Transport.USB) Transport.NFC else Transport.USB)
        }

    /** True if the key is known to support [cap]; unknown keys are treated as supporting everything. */
    fun supports(cap: Capability): Boolean {
        val caps = supportedCapabilities ?: return true
        return caps and cap.bit != 0
    }

    val isBio: Boolean
        get() = deviceInfo?.let {
            it.formFactor == FormFactor.USB_A_BIO || it.formFactor == FormFactor.USB_C_BIO || it.fpsVersion != null
        } ?: false

    /** FIDO-only products: Security Key series and YubiKey Bio FIDO Edition. */
    val isFidoOnly: Boolean
        get() = supportedCapabilities?.let { caps ->
            caps and (Capability.OTP.bit or Capability.OATH.bit or Capability.PIV.bit or
                Capability.OPENPGP.bit or Capability.HSMAUTH.bit) == 0
        } ?: false

    /** YubiKey 5.0+ style device configuration (per-application toggles, NFC, lock code). */
    val hasDeviceConfig: Boolean get() = version?.isAtLeast(5, 0, 0) ?: false

    /** YubiKey NEO / YubiKey 4 style USB interface mode switching. */
    val hasLegacyMode: Boolean
        get() = version?.let { it.isAtLeast(3, 0, 0) && it.isLessThan(5, 0, 0) } ?: false

    /** Device-wide reset exists on YubiKey Bio Multi-protocol Edition (firmware 5.6+). */
    val hasDeviceReset: Boolean
        get() = isBio && !isFidoOnly && (version?.isAtLeast(5, 6, 0) ?: false)
}

data class Message(val text: String, val isError: Boolean = false, val id: Long = System.nanoTime())

/** A dialog with a title, a body and optionally a value to copy. */
data class InfoDialog(val title: String, val body: String, val copyValue: String? = null)

/** A file the UI should offer to save (certificates, CSRs, ...). */
data class ExportFile(val suggestedName: String, val mimeType: String, val bytes: ByteArray)

typealias DeviceAction = suspend (YubiKeyDevice) -> Unit

/**
 * Owns YubiKey discovery and all communication with the key.
 *
 * Important YubiKit rule: a connection obtained via requestConnection() is
 * closed as soon as the callback returns. All work therefore happens inside
 * [connect], which runs the block within the callback and hands the result
 * back to the calling coroutine.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class YubiKeyCore(app: Application) {

    private val yubiKit = YubiKitManager(app)
    private val usbManager = app.getSystemService(android.hardware.usb.UsbManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private var usbDevice: UsbYubiKeyDevice? = null

    /**
     * The YubiKey from the most recent NFC tap. Android only reports a tag
     * once while it stays in the field, so a follow-up action (for example
     * unlocking OATH right after reading it) must reuse this device instead
     * of waiting for a second tap that never comes while the key is still
     * held against the phone.
     */
    private var nfcDevice: NfcYubiKeyDevice? = null
    private var usbStarted = false
    private var pending: Pair<String, DeviceAction>? = null

    /** Called after USB attach / NFC tap to refresh whatever screen is visible. */
    var screenRefresher: DeviceAction? = null

    /** Called when a different YubiKey (by serial) shows up. */
    var onKeyChanged: (() -> Unit)? = null

    /** Run once on the next USB attach (e.g. FIDO reset requires a fresh insert). */
    private var onNextUsbAttach: Pair<String, DeviceAction>? = null

    private val _link = MutableStateFlow(Link.NONE)
    val link: StateFlow<Link> = _link.asStateFlow()

    private val _keyInfo = MutableStateFlow<KeyInfo?>(null)
    val keyInfo: StateFlow<KeyInfo?> = _keyInfo.asStateFlow()

    private val _nfcAvailable = MutableStateFlow<Boolean?>(null)
    val nfcAvailable: StateFlow<Boolean?> = _nfcAvailable.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _tapPrompt = MutableStateFlow<String?>(null)
    val tapPrompt: StateFlow<String?> = _tapPrompt.asStateFlow()

    /** Shown while the key is waiting for a physical touch. */
    private val _touchPrompt = MutableStateFlow(false)
    val touchPrompt: StateFlow<Boolean> = _touchPrompt.asStateFlow()

    private val _message = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = _message.asStateFlow()

    private val _dialog = MutableStateFlow<InfoDialog?>(null)
    val dialog: StateFlow<InfoDialog?> = _dialog.asStateFlow()

    private val _export = MutableStateFlow<ExportFile?>(null)
    val export: StateFlow<ExportFile?> = _export.asStateFlow()

    val isUsb: Boolean get() = usbDevice != null

    fun toast(text: String) { _message.value = Message(text) }
    fun error(text: String) { usbLog("error shown: $text"); _message.value = Message(text, isError = true) }
    fun clearMessage() { _message.value = null }
    fun showDialog(d: InfoDialog) { _dialog.value = d }
    fun clearDialog() { _dialog.value = null }
    fun offerExport(f: ExportFile) { _export.value = f }
    fun clearExport() { _export.value = null }

    // ------------------------------------------------------------------
    // Discovery
    // ------------------------------------------------------------------

    fun startUsbDiscovery() {
        if (usbStarted) return
        usbStarted = true
        usbLog("discovery started")
        yubiKit.startUsbDiscovery(UsbConfiguration()) { device ->
            usbLog("key reported by YubiKit (${device.pid})")
            usbDevice = device
            usbDroppedAt = null
            _usbConnected.value = true
            // A passkey prompt over another app owns the key right now; don't compete for it.
            if (net.skorchin.ykmanager.passkey.PasskeyPromptState.active) {
                usbLog("left for the passkey prompt")
                _link.value = Link.USB
                device.setOnClosed { if (usbDevice === device) { onUsbGone(); _link.value = Link.NONE; _keyInfo.value = null } }
                return@startUsbDiscovery
            }
            _link.value = Link.USB
            device.setOnClosed {
                usbLog("key closed / unplugged")
                if (usbDevice === device) {
                    onUsbGone()
                    _link.value = Link.NONE
                    _keyInfo.value = null
                }
            }
            val once = onNextUsbAttach
            onNextUsbAttach = null
            if (once != null && pending === once) pending = null
            launchJob(device) {
                if (once != null) {
                    _tapPrompt.value = null
                    runGuarded(once.first) { once.second(device) }
                }
                runGuarded("read the key") { refreshAll(device) }
            }
        }
    }

    // ------------------------------------------------------------------
    // USB diagnostics (Settings > USB > USB status)
    // ------------------------------------------------------------------

    private val usbEvents = ArrayDeque<String>()

    /** Record a USB decision or event for the USB status card (last 30, no key data). */
    fun usbLog(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        synchronized(usbEvents) {
            usbEvents.addLast("$t  $msg")
            while (usbEvents.size > 50) usbEvents.removeFirst()
        }
    }

    /** Plain-text snapshot of what Android and the app currently see on USB. */
    fun usbStatusText(): String = buildString {
        val um = usbManager
        val devices = runCatching { um?.deviceList?.values?.toList() }.getOrNull()
        appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        appendLine("USB host support: ${if (um == null) "no USB service" else "yes"}")
        if (devices == null) appendLine("Attached USB devices: could not be read")
        else if (devices.isEmpty()) appendLine("Attached USB devices: none")
        else devices.forEach { d ->
            val yubico = d.vendorId == YUBICO_VENDOR_ID
            val access = runCatching { um!!.hasPermission(d) }.getOrNull()
            appendLine("Device %04x:%04x%s, %d interfaces, access %s".format(
                d.vendorId, d.productId, if (yubico) " (Yubico)" else "", d.interfaceCount,
                when (access) { true -> "granted"; false -> "NOT granted"; null -> "unknown" }))
            runCatching {
                appendLine("  interfaces: " + (0 until d.interfaceCount).joinToString(", ") { i ->
                    val f = d.getInterface(i)
                    "#${f.id} class %02x/%02x, %d endpoints".format(f.interfaceClass, f.interfaceSubclass, f.endpointCount)
                })
            }
        }
        _keyInfo.value?.let { k ->
            appendLine("Last key read: ${k.name}, firmware ${k.deviceInfo?.version ?: k.otpVersion ?: "?"}, over ${k.transport}")
        }
        appendLine("Discovery running: $usbStarted")
        val u = usbDevice
        appendLine("Key handed to the app: ${if (u == null) "no" else "yes (${u.pid})"}")
        appendLine("Link: ${_link.value}, key read: ${_keyInfo.value != null}, busy: ${_busy.value}")
        usbDroppedAt?.let { appendLine("Last USB drop: " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(it))) }
        appendLine("Passkey prompt active: ${net.skorchin.ykmanager.passkey.PasskeyPromptState.active}")
        appendLine("Recent USB events:")
        synchronized(usbEvents) { if (usbEvents.isEmpty()) appendLine("  (none)") else usbEvents.forEach { appendLine("  $it") } }
    }.trimEnd()

    /** One-line description of a USB device for the event log (IDs only, no key data). */
    private fun describeUsb(d: android.hardware.usb.UsbDevice?): String {
        if (d == null) return "no device in the intent"
        val access = runCatching { usbManager?.hasPermission(d) }.getOrNull()
        val listed = runCatching { usbManager?.deviceList?.values?.any { it.deviceName == d.deviceName } }.getOrNull()
        return "%04x:%04x, %d interfaces, access %s, listed by Android %s".format(
            d.vendorId, d.productId, d.interfaceCount,
            when (access) { true -> "granted"; false -> "NOT granted"; null -> "unknown" },
            when (listed) { true -> "yes"; false -> "NO"; null -> "unknown" })
    }

    private val usbWatch = android.os.Handler(android.os.Looper.getMainLooper())

    /** Log, now and shortly after, whether Android still lists the key (shows drops right after plug-in). */
    private fun watchAfterAttach(d: android.hardware.usb.UsbDevice?) {
        if (d == null) return
        for (delay in longArrayOf(1_000, 3_000)) usbWatch.postDelayed({
            val listed = runCatching { usbManager?.deviceList?.values?.any { it.deviceName == d.deviceName } }.getOrNull()
            usbLog("${delay / 1000} s after plug-in: Android ${if (listed == true) "still lists the key" else "no longer lists the key"}, handed to the app: ${usbDevice != null}")
            if (listed == true) rescanUsb()
        }, delay)
    }

    /** Android opened the app for a plugged-in key: record what it delivered and make sure the key gets used. */
    fun onUsbAttachIntent(d: android.hardware.usb.UsbDevice?) {
        usbLog("opened by Android for a plugged-in key: ${describeUsb(d)}")
        rescanUsb()
        watchAfterAttach(d)
    }

    init {
        // System attach/detach broadcasts, logged so USB status shows exactly when Android connects and drops the key.
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                val d = androidx.core.content.IntentCompat.getParcelableExtra(i, android.hardware.usb.UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
                when (i.action) {
                    android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED -> { usbLog("Android: device attached ${describeUsb(d)}"); watchAfterAttach(d) }
                    android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED -> usbLog("Android: device detached " + (d?.let { "%04x:%04x".format(it.vendorId, it.productId) } ?: ""))
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching { androidx.core.content.ContextCompat.registerReceiver(app, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { usbLog("could not watch USB attach/detach: ${it.javaClass.simpleName}") }
    }

    /** Restart USB discovery: YubiKit lists attached keys again and asks for access if it is missing. */
    fun reconnectUsb() {
        usbLog("reconnect requested")
        runCatching { yubiKit.stopUsbDiscovery() }
        usbStarted = false
        startUsbDiscovery()
    }

    private val _usbConnected = MutableStateFlow(false)
    /** A YubiKey is connected over USB and handed to the app (the main screen keeps the display on). */
    val usbConnected: StateFlow<Boolean> = _usbConnected.asStateFlow()

    /** When the last USB key went away, unless a key has been reported since. */
    @Volatile private var usbDroppedAt: Long? = null

    private fun onUsbGone() {
        usbDevice = null
        _usbConnected.value = false
        // Discovery restarts close the device too; only count it as gone if Android no longer lists it.
        if (!yubiKeyPluggedIn()) usbDroppedAt = System.currentTimeMillis()
    }

    /**
     * Explanation for the tap prompt when a key was on USB a little while ago but Android no
     * longer lists it. Samsung's "Block USB connections while locked" (and Android's Advanced
     * Protection USB protection) cut keyboard-type USB devices such as a YubiKey when the screen
     * locks, and keep them off until the key is plugged in again.
     */
    private fun usbDropReason(): String? {
        val at = usbDroppedAt ?: return null
        if (System.currentTimeMillis() - at > 60 * 60_000L) return null
        val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
        return "Android disconnected the key from USB at $t (this happens when the screen locks). " +
            "Unplug it and plug it back in to use USB, or tap instead."
    }

    /** True when a Yubico USB device is attached to the phone, whether or not it has been opened. */
    private fun yubiKeyPluggedIn(): Boolean = runCatching {
        usbManager?.deviceList?.values?.any { it.vendorId == YUBICO_VENDOR_ID }
    }.getOrNull() == true

    /**
     * Make sure a YubiKey that is plugged in right now is actually being used. Called
     * whenever the main screen comes to the front (including when Android opens the app
     * because a key was connected).
     *
     * Android sends its "device attached" broadcast before it grants USB access to the
     * default app, so YubiKit can see the key without access, ask for it, and never hear
     * back. A key plugged in during a passkey prompt is also deliberately left unread.
     * In both cases the key sits there unused until it is unplugged; this picks it up.
     */
    fun rescanUsb() {
        if (net.skorchin.ykmanager.passkey.PasskeyPromptState.active) return
        val um = usbManager ?: return
        val key = runCatching { um.deviceList.values.firstOrNull { it.vendorId == YUBICO_VENDOR_ID } }.getOrNull() ?: return
        // Only act once Android has granted access; if it has not (the user declined, or the prompt
        // is still open) leave it to YubiKit, so the permission prompt does not reappear on every resume.
        if (!um.hasPermission(key)) return
        val device = usbDevice
        when {
            !usbStarted -> startUsbDiscovery()
            device == null -> {
                // Restarting discovery makes YubiKit list attached devices again and see the granted access.
                runCatching { yubiKit.stopUsbDiscovery() }
                usbStarted = false
                startUsbDiscovery()
            }
            // Attached during a passkey prompt (or the first read failed): read it once now.
            _keyInfo.value == null && !_busy.value && rescanReadFor !== device -> {
                rescanReadFor = device
                launchJob(device) { runGuarded("read the key") { refreshAll(device) } }
            }
        }
    }

    /** The USB device [rescanUsb] last re-read, so a failing read is not retried on every resume. */
    private var rescanReadFor: UsbYubiKeyDevice? = null

    /** True while this activity holds NFC reader mode (taps come to the app, not to the system). */
    @Volatile private var nfcArmed = false

    /**
     * When true, the app deliberately releases NFC reader mode so Android handles
     * the YubiKey's NDEF tag itself (browser, Yubico Authenticator, ...). Only
     * offered on the OTP slots screen, to test the NDEF output; off everywhere else.
     */
    private val _systemHandlesNfc = MutableStateFlow(false)
    val systemHandlesNfc: StateFlow<Boolean> = _systemHandlesNfc.asStateFlow()

    fun setSystemHandlesNfc(activity: Activity, on: Boolean) {
        _systemHandlesNfc.value = on
        if (on) stopNfcDiscovery(activity) else startNfcDiscovery(activity)
    }

    /**
     * Re-arm reader mode only when it is not already held. Tearing it down and
     * re-enabling while a key is still on the phone restarts NFC discovery, and
     * in that gap the system can read the tag itself and open the NDEF link.
     */
    fun ensureNfcDiscovery(activity: Activity) {
        if (!nfcArmed) startNfcDiscovery(activity)
    }

    fun startNfcDiscovery(activity: Activity) {
        if (_systemHandlesNfc.value) return
        try {
            // skipNdefCheck: don't let Android read the NDEF record on every tap. It is slower,
            // makes the key emit an OTP for nothing, and is a path by which the system may act
            // on the record itself instead of handing the tag to this app.
            yubiKit.startNfcDiscovery(NfcConfiguration().timeout(30_000).skipNdefCheck(true), activity) { onNfcTap(it) }
            nfcArmed = true
            _nfcAvailable.value = true
            val fg = enableForegroundDispatch(activity)
            usbLog("NFC: reader mode on${if (fg) " (+ foreground dispatch)" else ""}")
        } catch (e: NfcNotAvailable) {
            nfcArmed = false
            _nfcAvailable.value = false
            usbLog("NFC: not available (${if (e.isDisabled) "turned off" else "no NFC"})")
        } catch (e: Exception) {
            nfcArmed = false
            usbLog("NFC: reader mode failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Backstop for reader mode. While the app is in front, route every tag the
     * system would otherwise dispatch (NDEF link, tech or tag intents) to this
     * activity, so a tap can never open the browser, Secure Folder or another
     * NFC app even if Android or the phone maker drops reader mode for a moment.
     * MainActivity.handleNfcIntent treats such an intent like any other tap.
     */
    private fun enableForegroundDispatch(activity: Activity): Boolean = runCatching {
        val adapter = android.nfc.NfcAdapter.getDefaultAdapter(activity) ?: return false
        val intent = android.content.Intent(activity, activity.javaClass)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
        val pi = android.app.PendingIntent.getActivity(activity, 0x4E46, intent, flags)
        adapter.enableForegroundDispatch(activity, pi, null, null)
        true
    }.getOrElse { usbLog("NFC: foreground dispatch failed: ${it.javaClass.simpleName}"); false }

    private fun disableForegroundDispatch(activity: Activity) {
        runCatching { android.nfc.NfcAdapter.getDefaultAdapter(activity)?.disableForegroundDispatch(activity) }
    }

    /** A tag delivered through an NFC intent rather than reader mode; treat it like a tap. */
    fun onNfcIntentTag(tag: android.nfc.Tag, ndefMessage: ByteArray?) {
        usbLog("NFC: tap arrived as a system intent (reader mode was ${if (nfcArmed) "on" else "off"})")
        onNfcTap(NfcYubiKeyDevice(tag, 30_000, intentTagExecutor), ndefMessage)
    }

    private val intentTagExecutor: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun stopNfcDiscovery(activity: Activity) {
        if (nfcArmed) usbLog("NFC: reader mode off")
        nfcArmed = false
        runCatching { yubiKit.stopNfcDiscovery(activity) }
        disableForegroundDispatch(activity)
    }

    fun close() {
        scope.cancel()
        if (usbStarted) yubiKit.stopUsbDiscovery()
    }

    /**
     * Handles a tap that arrived while nothing was waiting for the key (the
     * user's configurable "NFC tap" behaviour). Receives the NDEF message if
     * the tap came in through an NDEF intent. Returns true when it fully
     * handled the tap and no screen refresh should follow.
     */
    var idleTapHandler: (suspend (NfcYubiKeyDevice, ByteArray?) -> Boolean)? = null

    private fun onNfcTap(device: NfcYubiKeyDevice, intentNdef: ByteArray? = null) {
        if (usbDevice != null) { usbLog("NFC: tap ignored, a key is attached over USB"); return } // prefer the USB key
        usbLog("NFC: tap${if (pending != null) " for \"${pending?.first}\"" else ""}")
        nfcDevice = device
        val action = pending
        pending = null
        if (action != null && onNextUsbAttach === action) onNextUsbAttach = null
        _tapPrompt.value = null
        launchJob(device) {
            if (action != null) {
                runGuarded(action.first) { action.second(device) }
                refreshAfterNfc(device, afterAction = true)
            } else {
                val handler = idleTapHandler
                var handled = false
                if (handler != null) runGuarded("handle the tap") { handled = handler(device, intentNdef) }
                if (!handled) refreshAfterNfc(device, afterAction = false)
            }
            _link.value = Link.NFC
        }
    }

    /**
     * Refresh after an NFC interaction. If the key can no longer be reached
     * (lifted off, or still busy after a write) the action itself has already
     * been reported, so instead of a failure a short note asks for another tap.
     */
    private suspend fun refreshAfterNfc(device: NfcYubiKeyDevice, afterAction: Boolean) {
        val ok = try {
            refreshAll(device); true
        } catch (e: Exception) {
            if (e is UserFacingException) throw e
            false
        }
        if (!ok) {
            // No blocking "Scan your key" dialog here: the action (if any) has
            // already run and been reported, and the next tap refreshes the screen
            // anyway. Just leave a short, dismissable note.
            nfcDevice = null
            pending = null
            if (afterAction) {
                if (_message.value == null) toast("Done. Tap your key again any time to refresh what is shown.")
            } else {
                toast("The key moved away before it could be read. Tap it again to refresh.")
            }
        }
    }

    // ------------------------------------------------------------------
    // Running actions
    // ------------------------------------------------------------------

    /**
     * Run [action] against the key: immediately over USB, or on the next NFC
     * tap. After the action, the visible screen is refreshed.
     */
    /**
     * Run [action] on the YubiKey. USB always comes first: a plugged-in key is used
     * whenever Android lists one, and an NFC tap is requested only when there is no key
     * on USB or the USB key cannot be opened or read. The tap prompt then says why.
     */
    fun run(name: String, refresh: Boolean = true, action: DeviceAction) {
        val usb = usbDevice
        val job = name to action
        when {
            usb != null -> {
                usbLog("action \"$name\": using USB key")
                launchJob(usb) {
                    when (val r = attemptOnUsb(name) { action(usb) }) {
                        is UsbAttempt.TransportFailed -> {
                            usbLog("action \"$name\": USB failed (${describe(r.error)}); falling back to NFC")
                            askForTap(job, "Couldn't use the key over USB (${describe(r.error)}).")
                        }
                        UsbAttempt.Refused -> if (refresh) runGuarded("read the key") { refreshAll(usb) }
                        UsbAttempt.Done -> if (refresh) {
                            // Much of the work (listing passkeys, accounts...) happens in the refresh.
                            val rr = attemptOnUsb("read the key") { refreshAll(usb, guardScreen = false) }
                            if (rr is UsbAttempt.TransportFailed) {
                                usbLog("action \"$name\": USB read failed (${describe(rr.error)}); falling back to NFC")
                                askForTap(job, "Couldn't read the key over USB (${describe(rr.error)}).")
                            }
                        }
                    }
                }
            }
            yubiKeyPluggedIn() -> {
                // Plugged in but not handed over (yet). Restarting discovery re-checks access, and
                // asks for it if needed since the user just started this action. The action runs
                // as soon as the key is reported; after a few seconds without it, offer NFC too.
                usbLog("action \"$name\": key plugged in but not handed over; reconnecting")
                onNextUsbAttach = job
                pending = job
                _tapPrompt.value = "Connecting to the key on USB to $name…"
                runCatching { yubiKit.stopUsbDiscovery() }
                usbStarted = false
                startUsbDiscovery()
                scope.launch {
                    delay(USB_CONNECT_TIMEOUT_MS)
                    if (onNextUsbAttach === job && usbDevice == null) {
                        val granted = runCatching {
                            usbManager?.deviceList?.values?.firstOrNull { it.vendorId == YUBICO_VENDOR_ID }
                                ?.let { usbManager.hasPermission(it) }
                        }.getOrNull()
                        val why = when (granted) {
                            false -> "USB access for FobHelm was not granted"
                            null -> "the key was unplugged"
                            true -> "the key did not respond on USB"
                        }
                        usbLog("action \"$name\": USB not available ($why); NFC offered")
                        // Keep waiting for USB as well: whichever comes first runs the action.
                        _tapPrompt.value = "Couldn't connect over USB: $why. Hold your key against the back of the phone to $name, " +
                            "or unplug it and plug it back in."
                    }
                }
            }
            else -> {
                usbLog("action \"$name\": no key on USB; using NFC")
                runOnNfc(name, action, refresh, usbDropReason())
            }
        }
    }

    private sealed interface UsbAttempt {
        data object Done : UsbAttempt
        /** The key answered but refused (wrong PIN, unsupported option...); already reported. */
        data object Refused : UsbAttempt
        /** The USB key could not be opened or talked to. */
        data class TransportFailed(val error: Throwable) : UsbAttempt
    }

    /**
     * Like [runGuarded], but tells a key that answered (and refused) apart from a USB key
     * that could not be reached, so the caller can fall back to NFC only in the latter case.
     */
    private suspend fun attemptOnUsb(name: String, block: suspend () -> Unit): UsbAttempt = try {
        block(); UsbAttempt.Done
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: UserFacingException) {
        error(e.message ?: "Failed to $name"); UsbAttempt.Refused
    } catch (e: com.yubico.yubikit.core.application.ApplicationNotAvailableException) {
        UsbAttempt.TransportFailed(e)
    } catch (e: com.yubico.yubikit.core.application.CommandException) {
        error("Failed to $name: ${describe(e)}"); UsbAttempt.Refused
    } catch (e: Throwable) {
        UsbAttempt.TransportFailed(e)
    }

    /** Ask for an NFC tap to run [job], explaining why USB was not used. */
    private fun askForTap(job: Pair<String, DeviceAction>, reason: String) {
        pending = job
        _tapPrompt.value = "$reason Hold your key against the back of the phone to ${job.first}."
    }

    /**
     * Run [action] on the NFC key that is still on the phone if possible;
     * otherwise ask for a tap and run it then.
     */
    private fun runOnNfc(name: String, action: DeviceAction, refresh: Boolean, usbNote: String? = null) {
        val tapText = (usbNote?.let { "$it " } ?: "") + "Hold your key against the back of the phone to $name."
        val nfc = nfcDevice
        if (nfc == null) {
            pending = name to action
            _tapPrompt.value = tapText
            return
        }
        launchJob(nfc) {
            // Probe first so an action is never started on a key that has gone away.
            val present = runCatching { connect(nfc, SmartCardConnection::class.java) { true } }.getOrDefault(false)
            if (present) {
                runGuarded(name) { action(nfc) }
                if (refresh) refreshAfterNfc(nfc, afterAction = true)
            } else {
                nfcDevice = null
                pending = name to action
                _tapPrompt.value = tapText
            }
        }
    }

    /** Like [run] but waits for the next USB insertion (USB) or tap (NFC). */
    fun runOnFreshInsert(name: String, action: DeviceAction) {
        if (usbDevice != null) {
            onNextUsbAttach = name to action
            _tapPrompt.value =
                "Unplug your key, then plug it back in to $name. Touch it when it blinks."
        } else {
            run(name, action = action)
        }
    }

    fun refreshNow() {
        val usb = usbDevice
        if (usb != null) launchJob(usb) { runGuarded("read the key") { refreshAll(usb) } }
        else {
            pending = null
            runOnNfc("read the key", { _ -> }, refresh = true)
        }
    }

    /** A Yubico device is attached on USB (opened or not). */
    val usbKeyPresent: Boolean get() = yubiKeyPluggedIn()

    /**
     * From the tap prompt: try the waiting action over USB once more (reconnecting first). If the
     * key still isn't handed over within a few seconds, the tap prompt comes back.
     */
    fun retryOnUsb() {
        val job = pending ?: return
        usbLog("action \"${job.first}\": retrying over USB from the tap prompt")
        _tapPrompt.value = null
        val ready = usbDevice
        if (ready != null) {
            pending = null
            run(job.first, action = job.second)
            return
        }
        onNextUsbAttach = job
        reconnectUsb()
        scope.launch {
            delay(USB_CONNECT_TIMEOUT_MS)
            if (onNextUsbAttach === job) {
                onNextUsbAttach = null
                askForTap(job, "The key still isn't available over USB.")
            }
        }
    }

    fun cancelPrompt() {
        pending = null
        onNextUsbAttach = null
        _tapPrompt.value = null
    }

    private fun launchJob(device: YubiKeyDevice, block: suspend () -> Unit) {
        scope.launch {
            _busy.value = true
            try {
                block()
            } finally {
                _busy.value = false
                _touchPrompt.value = false
            }
        }
    }

    private suspend fun runGuarded(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: UserFacingException) {
            error(e.message ?: "Failed to $name")
        } catch (e: Throwable) {
            error("Failed to $name: ${describe(e)}")
        }
    }

    /** Serial of the last YubiKey read, kept across unplugging so a key swap is noticed. */
    @Volatile private var lastSerial: Int? = null

    private suspend fun refreshAll(device: YubiKeyDevice, guardScreen: Boolean = true) {
        val old = _keyInfo.value
        val info = readKeyInfo(device)
        if (info.deviceInfo == null && info.otpState == null) throw java.io.IOException("The key could not be read")
        // Compare with the last key seen, not only the current one: unplugging clears the current key
        // info, and a different key plugged in afterwards must still count as a change.
        val previous = old?.serial ?: lastSerial
        if (previous != null && info.serial != null && previous != info.serial) {
            usbLog("a different key is connected")
            onKeyChanged?.invoke()
        }
        val switched = previous != null && info.serial != null && previous != info.serial
        if (info.serial != null) lastSerial = info.serial
        _keyInfo.value = info
        if (switched) toast("Switched to ${info.name} (serial ${info.serial})")
        screenRefresher?.let { r ->
            if (device is NfcYubiKeyDevice || !guardScreen) r(device) // failures handled by the caller
            else runGuarded("read data") { r(device) }
        }
    }

    /**
     * One way of reading the key's details. Over USB the outcome and timing go into the USB
     * status log, so a key that is handed over but can't be read shows which interface failed and why.
     */
    private suspend fun <T> readStep(usb: UsbYubiKeyDevice?, label: String, block: suspend () -> T): T? {
        val start = android.os.SystemClock.elapsedRealtime()
        return try {
            block().also { if (usb != null) usbLog("read via $label: ok (${android.os.SystemClock.elapsedRealtime() - start} ms)") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (usb != null) usbLog("read via $label failed after ${android.os.SystemClock.elapsedRealtime() - start} ms: " +
                "${e.javaClass.simpleName}: ${describe(e)}")
            null
        }
    }

    private suspend fun readKeyInfo(device: YubiKeyDevice): KeyInfo {
        val usb = device as? UsbYubiKeyDevice
        val pid: UsbPid? = usb?.pid
        val keyType: YubiKeyType? = pid?.takeIf { it != UsbPid.OTHER }?.type

        // DeviceUtil.readInfo understands every generation (Standard, NEO, 4, 5,
        // Bio, Security Key) and synthesises a DeviceInfo for keys that have no
        // Management application. Try the richest interface first.
        var deviceInfo: DeviceInfo? = null
        if (device.supportsConnection(SmartCardConnection::class.java)) {
            deviceInfo = readStep(usb, "smart card (CCID)") {
                connect(device, SmartCardConnection::class.java) { DeviceUtil.readInfo(it, pid) }
            }
        }
        if (deviceInfo == null && usb != null && usb.supportsConnection(OtpConnection::class.java)) {
            deviceInfo = readStep(usb, "OTP (keyboard HID)") {
                withContext(Dispatchers.IO) {
                    val c = usb.openConnection(OtpConnection::class.java)
                    try { DeviceUtil.readInfo(c, pid) } finally { runCatching { c.close() } }
                }
            }
        }
        if (deviceInfo == null && device.supportsConnection(FidoConnection::class.java)) {
            deviceInfo = readStep(usb, "FIDO (HID)") {
                connect(device, FidoConnection::class.java) { DeviceUtil.readInfo(it, pid) }
            }
        }
        if (deviceInfo == null) {
            deviceInfo = readStep(usb, "management") { management(device) { it.deviceInfo } }
        }

        val otpCapable = deviceInfo?.let { d ->
            (d.getSupportedCapabilities(Transport.USB) or d.getSupportedCapabilities(Transport.NFC)) and Capability.OTP.bit != 0
        } ?: true
        val otp = if (!otpCapable) null else runCatching {
            otp(device) { s ->
                Triple(
                    s.configurationState,
                    s.version,
                    runCatching { s.serialNumber }.getOrNull()
                )
            }
        }.getOrNull()
        val name = deviceInfo?.let { runCatching { DeviceUtil.getName(it, keyType) }.getOrNull() }
            ?: when (keyType) {
                YubiKeyType.YKS -> "YubiKey Standard"
                YubiKeyType.NEO -> "YubiKey NEO"
                YubiKeyType.SKY -> "Security Key by Yubico"
                YubiKeyType.YKP -> "YubiKey Plus"
                else -> "YubiKey"
            }
        return KeyInfo(
            transport = device.transport,
            deviceInfo = deviceInfo,
            otpState = otp?.first,
            otpVersion = otp?.second,
            serial = deviceInfo?.serialNumber ?: otp?.third,
            name = name,
            keyType = keyType,
        )
    }

    // ------------------------------------------------------------------
    // Connections and sessions
    // ------------------------------------------------------------------

    /** Marks a failure to open the connection, as opposed to a failure inside [connect]'s block. */
    private class OpenFailed(cause: Throwable) : Exception(cause)

    /**
     * Open a connection and run [block] while it is open.
     *
     * Over NFC every call re-connects the ISO-DEP link, and Android refuses
     * the reconnect with a bare IOException while the key is still busy
     * (for instance writing flash right after a FIDO credential was deleted).
     * Opening is therefore retried briefly; [block] itself is never re-run.
     */
    suspend fun <C : YubiKeyConnection, T> connect(
        device: YubiKeyDevice,
        type: Class<C>,
        block: (C) -> T,
    ): T {
        var attempt = 0
        while (true) {
            val outcome = suspendCancellableCoroutine<Result<T>> { cont ->
                device.requestConnection(type) { result ->
                    val conn = try { result.value } catch (e: Throwable) {
                        cont.resume(Result.failure(OpenFailed(e))); return@requestConnection
                    }
                    cont.resume(runCatching { block(conn) })
                }
            }
            val e = outcome.exceptionOrNull() ?: return outcome.getOrThrow()
            if (e is OpenFailed) {
                if (device is NfcYubiKeyDevice && attempt++ < 8) { delay(150); continue }
                throw e.cause ?: e
            }
            throw e
        }
    }

    suspend fun <T> smartCard(device: YubiKeyDevice, block: (SmartCardConnection) -> T): T {
        if (!device.supportsConnection(SmartCardConnection::class.java)) {
            throw UserFacingException(
                "The smart card (CCID) interface is not available. Enable it under Applications."
            )
        }
        return connect(device, SmartCardConnection::class.java, block)
    }

    suspend fun <T> management(device: YubiKeyDevice, block: (ManagementSession) -> T): T = when {
        device.supportsConnection(SmartCardConnection::class.java) ->
            connect(device, SmartCardConnection::class.java) { c -> ManagementSession(c).useSession(block) }
        device.supportsConnection(OtpConnection::class.java) ->
            connect(device, OtpConnection::class.java) { c -> ManagementSession(c).useSession(block) }
        device.supportsConnection(FidoConnection::class.java) ->
            connect(device, FidoConnection::class.java) { c -> ManagementSession(c).useSession(block) }
        else -> throw UserFacingException("No supported interface for device management")
    }

    /**
     * Run an OTP session.
     *
     * Over USB this deliberately does NOT use requestConnection(OtpConnection):
     * YubiKit caches that HID connection and reuses it, and once the app's
     * refresh cycle has interleaved smart card requests with it the stale
     * cached connection makes feature report reads fail with
     * "Unexpected amount of data read: -1" when programming a slot. A dedicated
     * connection is opened and closed per operation instead, and a transport
     * error of that kind is retried once.
     */
    suspend fun <T> otp(device: YubiKeyDevice, block: (YubiOtpSession) -> T): T {
        val usb = device as? UsbYubiKeyDevice
        if (usb != null && usb.supportsConnection(OtpConnection::class.java)) {
            for (attempt in 0 until 2) {
                try {
                    return withContext(Dispatchers.IO) {
                        val connection = usb.openConnection(OtpConnection::class.java)
                        try {
                            YubiOtpSession(connection).useSession(block)
                        } finally {
                            runCatching { connection.close() }
                        }
                    }
                } catch (e: IOException) {
                    if (attempt == 1 || !isHidTransportError(e)) throw e
                    delay(400)
                }
            }
        }
        if (device.supportsConnection(SmartCardConnection::class.java)) {
            return connect(device, SmartCardConnection::class.java) { c -> YubiOtpSession(c).useSession(block) }
        }
        throw UserFacingException(
            "The OTP application is not reachable. Enable YubicoOTP under Applications."
        )
    }

    private fun isHidTransportError(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            if (t.message?.contains("Unexpected amount of data") == true) return true
            t = t.cause
        }
        return false
    }

    suspend fun <T> fido(device: YubiKeyDevice, block: (Ctap2Session) -> T): T = when {
        device.supportsConnection(FidoConnection::class.java) ->
            connect(device, FidoConnection::class.java) { c -> Ctap2Session(c).useSession(block) }
        device.supportsConnection(SmartCardConnection::class.java) ->
            connect(device, SmartCardConnection::class.java) { c -> Ctap2Session(c).useSession(block) }
        else -> throw UserFacingException("FIDO2 is not reachable. Enable it under Applications.")
    }

    /** A CommandState that shows a "touch your key" prompt while the key waits. */
    fun touchState(): CommandState = object : CommandState() {
        override fun onKeepAliveStatus(status: Byte) {
            _touchPrompt.value = status == STATUS_UPNEEDED
        }
    }

    fun showTouchPrompt(show: Boolean) { _touchPrompt.value = show }

    companion object {
        /** Yubico's USB vendor ID (0x1050); every YubiKey enumerates with it. */
        const val YUBICO_VENDOR_ID = 0x1050

        /** How long to wait for a plugged-in key to be handed over before also offering NFC. */
        const val USB_CONNECT_TIMEOUT_MS = 4_000L

        fun describe(e: Throwable): String {
            val root = generateSequence(e) { it.cause }.last()
            val msg = (e.message?.takeIf { it.isNotBlank() } ?: root.message)
            return msg ?: e.javaClass.simpleName
        }
    }
}

/** An exception whose message is meant to be shown to the user as-is. */
class UserFacingException(message: String) : Exception(message)

internal inline fun <S : Closeable, T> S.useSession(block: (S) -> T): T {
    try {
        return block(this)
    } finally {
        try { close() } catch (_: Exception) { }
    }
}
