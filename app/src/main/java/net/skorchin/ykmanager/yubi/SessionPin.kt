package net.skorchin.ykmanager.yubi

/**
 * The FIDO PIN typed in to unlock passkeys, kept in memory only (never stored) while the same
 * YubiKey is in use. It is bound to that key's serial on first successful use and dropped as soon
 * as a different key shows up, so it is never tried on another key (each wrong try costs one of
 * the key's 8 PIN retries). Forgetting overwrites the characters before letting go of them.
 */
class SessionPin {
    private var pin: CharArray? = null

    /** Serial of the key [pin] belongs to; null until it has been used on a key with a serial. */
    var boundSerial: Int? = null
        private set

    /** Set when [get] dropped the PIN because another key is connected; the caller logs and clears it. */
    var forgotForOtherKey = false

    /** The PIN for the key with [currentSerial], or null (forgetting it) if that is a different key. */
    fun get(currentSerial: Int?): CharArray? {
        val p = pin ?: return null
        if (UsbRouting.isKeySwitch(boundSerial, currentSerial)) {
            forget()
            forgotForOtherKey = true
            return null
        }
        return p
    }

    /** Replace the PIN (null forgets it). A new PIN is unbound until [bind] is called. */
    fun set(value: CharArray?) {
        forget()
        pin = value
    }

    /** The PIN worked on the key with [serial]: tie it to that key, unless it is already tied. */
    fun bind(serial: Int?) { if (boundSerial == null) boundSerial = serial }

    fun forget() {
        pin?.fill('\u0000')
        pin = null
        boundSerial = null
    }
}
