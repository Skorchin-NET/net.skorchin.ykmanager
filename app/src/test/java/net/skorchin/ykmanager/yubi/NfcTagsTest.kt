package net.skorchin.ykmanager.yubi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NfcTagsTest {
    private val denial = "Permission Denial: Tag ( ID: 27 E5 B7 6E 02 B7 E5 ) is out of date"

    @Test fun recognisesStaleTagDirectly() {
        assertTrue(NfcTags.isStaleTag(SecurityException(denial)))
    }

    @Test fun recognisesStaleTagWrapped() {
        val wrapped = IOException("openConnection(SmartCardConnection) exception: $denial", SecurityException(denial))
        assertTrue(NfcTags.isStaleTag(wrapped))
        assertTrue(NfcTags.isStaleTag(RuntimeException("outer", IOException("x", SecurityException(denial)))))
    }

    @Test fun ignoresOtherErrors() {
        assertFalse(NfcTags.isStaleTag(IOException("Tag was lost.")))
        assertFalse(NfcTags.isStaleTag(SecurityException("Permission Denial: not allowed")))
    }
}
