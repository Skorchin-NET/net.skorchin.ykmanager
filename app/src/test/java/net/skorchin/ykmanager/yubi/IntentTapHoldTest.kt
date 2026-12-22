package net.skorchin.ykmanager.yubi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentTapHoldTest {

    private fun tap(name: String) = IntentTapHold.Tap(name, null)

    @Test fun intentTapIsUsedWhenNoReaderTapArrives() {
        val h = IntentTapHold<String>()
        val t = tap("intent"); h.hold(t)
        assertTrue(h.claimAfterGrace(t))
        assertFalse("used only once", h.claimAfterGrace(t))
    }

    @Test fun readerTapReplacesTheHeldIntentTap() {
        val h = IntentTapHold<String>()
        val t = tap("intent"); h.hold(t)
        assertSame(t, h.takeForReaderTap())
        assertFalse("the stale intent tag must not run after the reader tap", h.claimAfterGrace(t))
        assertNull(h.takeForReaderTap())
    }

    @Test fun newerIntentTapWinsOverAnOlderOne() {
        val h = IntentTapHold<String>()
        val old = tap("old"); val new = tap("new")
        h.hold(old); h.hold(new)
        assertFalse(h.claimAfterGrace(old))
        assertTrue(h.claimAfterGrace(new))
    }

    @Test fun readerTapWithNothingHeld() {
        assertNull(IntentTapHold<String>().takeForReaderTap())
    }
}
