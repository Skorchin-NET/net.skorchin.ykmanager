package net.skorchin.ykmanager.yubi

import com.yubico.yubikit.core.application.ApplicationNotAvailableException
import com.yubico.yubikit.core.application.CommandException

/**
 * The decisions YubiKeyCore makes about USB and NFC, as pure functions so they can be unit-tested
 * without a phone or a key. YubiKeyCore supplies the current state and acts on the answer.
 */
object UsbRouting {

    /** Where an action should run. */
    enum class Route {
        /** A key is open on USB: use it. */
        USB,
        /** Android lists a YubiKey but the app has not been handed it yet: reconnect and wait. */
        RECONNECT,
        /** No key on USB: use (or ask for) an NFC tap. */
        NFC,
    }

    /** USB always comes first; NFC only when there is no key on USB at all. */
    fun route(usbHandedOver: Boolean, yubicoAttached: Boolean): Route = when {
        usbHandedOver -> Route.USB
        yubicoAttached -> Route.RECONNECT
        else -> Route.NFC
    }

    /** How a USB attempt ended. */
    enum class Outcome {
        DONE,
        /** The key answered but refused (wrong PIN, unsupported option...). Don't fall back to NFC. */
        REFUSED,
        /** The USB key could not be opened or talked to. Fall back to NFC. */
        TRANSPORT_FAILED,
    }

    /** Classifies an exception thrown by an action run over USB. */
    fun classify(e: Throwable): Outcome = when (e) {
        is UserFacingException -> Outcome.REFUSED
        // The application is switched off on USB but may still be on over NFC.
        is ApplicationNotAvailableException -> Outcome.TRANSPORT_FAILED
        is CommandException -> Outcome.REFUSED
        else -> Outcome.TRANSPORT_FAILED
    }

    /** Why a plugged-in key wasn't handed over in time, from Android's permission answer for it. */
    fun connectFailureReason(accessGranted: Boolean?): String = when (accessGranted) {
        false -> "USB access for FobHelm was not granted"
        null -> "the key was unplugged"
        true -> "the key did not respond on USB"
    }

    /** A USB drop older than this is no longer mentioned in the tap prompt. */
    const val DROP_NOTE_WINDOW_MS = 60 * 60_000L

    /**
     * Explanation for the tap prompt when a key was on USB a little while ago but Android no
     * longer lists it. Samsung's "Block USB connections while locked" (and Android's Advanced
     * Protection USB protection) cut keyboard-type USB devices such as a YubiKey when the screen
     * locks, and keep them off until the key is plugged in again.
     */
    fun dropReason(droppedAt: Long?, now: Long, formatTime: (Long) -> String): String? {
        val at = droppedAt ?: return null
        if (now - at > DROP_NOTE_WINDOW_MS) return null
        return "Android disconnected the key from USB at ${formatTime(at)} (this happens when the screen locks). " +
            "Unplug it and plug it back in to use USB, or tap instead."
    }

    /**
     * True when the key just read is a different YubiKey from the last one seen. [previous] is
     * the last known serial, kept across unplugging, so a swap while unplugged still counts.
     * Keys without a readable serial never count as a switch.
     */
    fun isKeySwitch(previous: Int?, current: Int?): Boolean =
        previous != null && current != null && previous != current

    /** What [YubiKeyCore.rescanUsb] should do when the main screen comes to the front. */
    enum class Rescan { NOTHING, START_DISCOVERY, RESTART_DISCOVERY, READ_KEY }

    fun rescan(
        passkeyPromptActive: Boolean,
        yubicoAttachedWithAccess: Boolean,
        discoveryRunning: Boolean,
        keyHandedOver: Boolean,
        keyRead: Boolean,
        busy: Boolean,
        alreadyRereadThisKey: Boolean,
    ): Rescan = when {
        // A passkey prompt over another app owns the key right now.
        passkeyPromptActive -> Rescan.NOTHING
        // No key, or Android hasn't granted access: leave it to YubiKit so the permission
        // prompt does not reappear on every resume.
        !yubicoAttachedWithAccess -> Rescan.NOTHING
        !discoveryRunning -> Rescan.START_DISCOVERY
        // Restarting discovery makes YubiKit list attached devices again and see the granted access.
        !keyHandedOver -> Rescan.RESTART_DISCOVERY
        // Attached during a passkey prompt (or the first read failed): read it once now.
        !keyRead && !busy && !alreadyRereadThisKey -> Rescan.READ_KEY
        else -> Rescan.NOTHING
    }

    /** HID "Unexpected amount of data" errors from a stale cached OTP connection; worth one retry. */
    fun isHidTransportError(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { it.message?.contains("Unexpected amount of data") == true }

    /** Short message for an exception: its own message, else the root cause's, else its class name. */
    fun describe(e: Throwable): String {
        val root = generateSequence(e) { it.cause }.last()
        val msg = (e.message?.takeIf { it.isNotBlank() } ?: root.message)
        return msg ?: e.javaClass.simpleName
    }
}

/** The last [capacity] USB/NFC events for Settings → USB status. Never holds key data. */
class UsbEventLog(private val capacity: Int = 50, private val clock: () -> String) {
    private val events = ArrayDeque<String>()

    fun add(msg: String) = synchronized(events) {
        events.addLast("${clock()}  $msg")
        while (events.size > capacity) events.removeFirst()
    }

    fun snapshot(): List<String> = synchronized(events) { events.toList() }
}
