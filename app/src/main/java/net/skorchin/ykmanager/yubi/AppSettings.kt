package net.skorchin.ykmanager.yubi

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.core.content.edit

/** What to do when a YubiKey is tapped over NFC while no action is waiting for it. */
enum class NfcTapAction(val label: String, val description: String) {
    REFRESH(
        "Refresh the current screen",
        "Read the key and update whatever screen is open.",
    ),
    ACCOUNTS(
        "Open Accounts and show codes",
        "Switch to the Accounts screen and read the TOTP/HOTP codes from the key.",
    ),
    COPY_OTP(
        "Copy the NDEF one-time password",
        "Read the key's NDEF record (the OTP it would type into a browser) and copy the one-time password to the clipboard. Also works when another app is in front: FobHelm opens briefly, copies, and returns you to that app.",
    ),
    SHOW_OTP(
        "Show the NDEF one-time password",
        "Read the NDEF record and show the one-time password with a Copy button.",
    ),
    OPEN_LINK(
        "Open the NDEF link",
        "Open the URL from the NDEF record in the browser, as Android does when this app is not running.",
    ),
    NOTHING(
        "Do nothing",
        "Ignore taps unless an action is waiting for the key.",
    ),
}

/** Small persisted preferences store. */
class AppSettings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _nfcTapAction = MutableStateFlow(
        prefs.getString(KEY_NFC_TAP, null)?.let { v -> NfcTapAction.entries.firstOrNull { it.name == v } }
            ?: NfcTapAction.REFRESH
    )
    val nfcTapAction: StateFlow<NfcTapAction> = _nfcTapAction.asStateFlow()

    private val _copyOnShow = MutableStateFlow(prefs.getBoolean(KEY_COPY_ON_SHOW, false))
    /** When showing the OTP, also place it on the clipboard. */
    val copyOnShow: StateFlow<Boolean> = _copyOnShow.asStateFlow()

    fun setNfcTapAction(a: NfcTapAction) {
        _nfcTapAction.value = a
        prefs.edit { putString(KEY_NFC_TAP, a.name) }
        syncNfcTextHandler()
    }

    /**
     * A YubiKey whose NDEF output is a text record (text mode, or a static password)
     * matches no app, so when FobHelm is not in front Android shows its own
     * "New tag scanned" box with the raw keyboard scan codes. While the tap action is
     * to copy or show the OTP, register the app for NDEF text records (a disabled-by-
     * default activity alias) so the tap is decoded here instead; otherwise leave
     * text tags to the system.
     */
    fun syncNfcTextHandler() {
        val on = _nfcTapAction.value == NfcTapAction.COPY_OTP || _nfcTapAction.value == NfcTapAction.SHOW_OTP
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val pm = appContext.packageManager
        val cn = ComponentName(appContext, NFC_TEXT_ALIAS)
        if (pm.getComponentEnabledSetting(cn) != state)
            runCatching { pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP) }
    }

    private val _openOnUsb = MutableStateFlow(prefs.getBoolean(KEY_OPEN_ON_USB, true))
    /**
     * Register FobHelm as an app for a plugged-in YubiKey, so Android offers to open it
     * (with "Always open FobHelm when YubiKey is connected"). On by default.
     */
    val openOnUsb: StateFlow<Boolean> = _openOnUsb.asStateFlow()

    fun setOpenOnUsb(v: Boolean) {
        _openOnUsb.value = v
        prefs.edit { putBoolean(KEY_OPEN_ON_USB, v) }
        syncUsbAttachHandler()
    }

    /** Enable or disable the USB-attach activity to match [openOnUsb]. */
    fun syncUsbAttachHandler() {
        val state = if (_openOnUsb.value) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val pm = appContext.packageManager
        val cn = ComponentName(appContext, USB_ATTACH_ACTIVITY)
        if (pm.getComponentEnabledSetting(cn) != state)
            runCatching { pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP) }
    }

    /** Whether the USB-attach entry point is currently enabled in the package manager. */
    fun usbAttachComponentEnabled(): Boolean {
        val st = appContext.packageManager.getComponentEnabledSetting(ComponentName(appContext, USB_ATTACH_ACTIVITY))
        return st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT || st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    init { syncNfcTextHandler(); syncUsbAttachHandler() }

    fun setCopyOnShow(v: Boolean) {
        _copyOnShow.value = v
        prefs.edit { putBoolean(KEY_COPY_ON_SHOW, v) }
    }

    private val _otpOutput = MutableStateFlow(
        prefs.getString(KEY_OTP_OUTPUT, null)
            ?.let { runCatching { OtpOutputSettings.fromJson(org.json.JSONObject(it)) }.getOrNull() }
            ?: OtpOutputSettings()
    )
    /** Output settings used whenever an OTP slot is programmed (Personalization Tool "Settings"). */
    val otpOutput: StateFlow<OtpOutputSettings> = _otpOutput.asStateFlow()

    fun setOtpOutput(v: OtpOutputSettings) {
        _otpOutput.value = v
        prefs.edit { putString(KEY_OTP_OUTPUT, v.toJson().toString()) }
    }

    private val _scpOverNfc = MutableStateFlow(prefs.getBoolean(KEY_SCP_NFC, false))
    /** Encrypt smart card traffic over NFC with SCP11b (firmware 5.7.2+). Off by default. */
    val scpOverNfc: StateFlow<Boolean> = _scpOverNfc.asStateFlow()

    fun setScpOverNfc(v: Boolean) {
        _scpOverNfc.value = v
        prefs.edit { putBoolean(KEY_SCP_NFC, v) }
    }

    private val _reviewedAdvisories = MutableStateFlow(
        prefs.getStringSet(KEY_REVIEWED_ADVISORIES, emptySet())?.toSet() ?: emptySet()
    )
    /**
     * Security advisories the user has marked as reviewed, stored as "<key id>|<advisory id>"
     * so a reviewed advisory stays hidden only for that key. Nothing else about the key is kept.
     */
    val reviewedAdvisories: StateFlow<Set<String>> = _reviewedAdvisories.asStateFlow()

    fun setAdvisoryReviewed(keyId: String, advisoryId: String, reviewed: Boolean) {
        val entry = "$keyId|$advisoryId"
        val next = if (reviewed) _reviewedAdvisories.value + entry else _reviewedAdvisories.value - entry
        _reviewedAdvisories.value = next
        prefs.edit { putStringSet(KEY_REVIEWED_ADVISORIES, next) }
    }

    companion object {
        private const val KEY_REVIEWED_ADVISORIES = "reviewed_security_advisories"
        private const val KEY_SCP_NFC = "scp11b_over_nfc"
        /** Activity alias in the manifest that receives NDEF text-record taps. */
        const val NFC_TEXT_ALIAS = "net.skorchin.ykmanager.NdefTextTap"
        /** Activity alias of the main screen that receives USB_DEVICE_ATTACHED for YubiKeys. */
        const val USB_ATTACH_ACTIVITY = "net.skorchin.ykmanager.UsbAttach"
        private const val KEY_OPEN_ON_USB = "open_on_usb_attach"
        private const val KEY_NFC_TAP = "nfc_tap_action"
        private const val KEY_COPY_ON_SHOW = "nfc_copy_on_show"
        private const val KEY_OTP_OUTPUT = "otp_output_settings"
    }
}
