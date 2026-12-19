package net.skorchin.ykmanager.yubi

/** Helpers for NFC tags handed to the app. */
object NfcTags {
    /**
     * How long a tap delivered as a system intent is held, waiting for reader mode
     * (re-armed on resume) to deliver a fresh read of the same key.
     */
    const val INTENT_TAP_GRACE_MS = 700L

    /**
     * True when [e] (or a cause) is Android refusing a Tag object that has been superseded
     * by a newer discovery of the same key: "Permission Denial: Tag ( ID: ... ) is out of date".
     */
    fun isStaleTag(e: Throwable): Boolean {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth++ < 10) {
            val msg = t.message.orEmpty()
            if (msg.contains("out of date", ignoreCase = true) && msg.contains("Tag", ignoreCase = true)) return true
            t = t.cause
        }
        return false
    }
}
