package net.skorchin.ykmanager.yubi

/**
 * Holds a tap that arrived as a system NFC intent for a short grace period
 * ([NfcTags.INTENT_TAP_GRACE_MS]). Re-arming reader mode re-discovers a key that is still on the
 * phone, which makes the intent's Tag "out of date", so a reader-mode tap in that window
 * replaces the held one. Only if none arrives is the intent tap used (see YubiKeyCore.onNfcIntentTag).
 *
 * Generic over the device type so the hand-off rules are unit-tested without Android (IntentTapHoldTest).
 */
class IntentTapHold<D : Any> {
    class Tap<D : Any>(val device: D, val ndef: ByteArray?)

    private var held: Tap<D>? = null

    /** Hold [tap], replacing any tap still being held. */
    @Synchronized fun hold(tap: Tap<D>) { held = tap }

    /** A reader-mode tap arrived: release the held intent tap (so it is never used) and return it. */
    @Synchronized fun takeForReaderTap(): Tap<D>? = held.also { held = null }

    /** The grace period for [tap] ended: true if it is still the held tap and should be used now. */
    @Synchronized fun claimAfterGrace(tap: Tap<D>): Boolean =
        if (held === tap) { held = null; true } else false
}
