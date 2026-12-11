package net.skorchin.ykmanager.yubi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPinTest {

    @Test fun keptForTheSameKey() {
        val p = SessionPin()
        p.set("123456".toCharArray()); p.bind(1111)
        assertArrayEquals("123456".toCharArray(), p.get(1111))
        assertFalse(p.forgotForOtherKey)
    }

    @Test fun forgottenWhenADifferentKeyIsConnected() {
        val p = SessionPin()
        val typed = "123456".toCharArray()
        p.set(typed); p.bind(1111)
        assertNull(p.get(2222))
        assertTrue(p.forgotForOtherKey)
        // Never comes back, even with the first key again, and the characters were wiped.
        assertNull(p.get(1111))
        assertTrue(typed.all { it == '\u0000' })
        assertNull(p.boundSerial)
    }

    @Test fun unboundPinIsNotDroppedBeforeFirstUse() {
        val p = SessionPin()
        p.set("123456".toCharArray())
        assertArrayEquals("123456".toCharArray(), p.get(2222))
    }

    @Test fun keyWithoutSerialKeepsThePin() {
        val p = SessionPin()
        p.set("123456".toCharArray()); p.bind(1111)
        assertArrayEquals("123456".toCharArray(), p.get(null))
    }

    @Test fun bindingDoesNotMoveToAnotherKey() {
        val p = SessionPin()
        p.set("123456".toCharArray()); p.bind(1111); p.bind(2222)
        assertNull(p.get(2222))
    }

    @Test fun settingANewPinWipesTheOldOneAndUnbinds() {
        val p = SessionPin()
        val old = "123456".toCharArray()
        p.set(old); p.bind(1111)
        p.set("654321".toCharArray())
        assertTrue(old.all { it == '\u0000' })
        assertNull(p.boundSerial)
        assertArrayEquals("654321".toCharArray(), p.get(2222))
    }

    @Test fun clearingForgets() {
        val p = SessionPin()
        p.set("123456".toCharArray()); p.forget()
        assertNull(p.get(1111))
        p.set(null)
        assertNull(p.get(1111))
    }
}
