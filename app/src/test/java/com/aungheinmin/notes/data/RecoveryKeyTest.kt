package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryKeyTest {
    @Test
    fun aNewKeyIsSixGroupsOfFour() {
        val key = RecoveryKey.generate()
        assertTrue(key, Regex("[0-9A-Z]{4}(-[0-9A-Z]{4}){5}").matches(key))
        assertEquals(key.replace("-", ""), RecoveryKey.normalize(key))
        assertNotEquals(key, RecoveryKey.generate())
    }

    @Test
    fun typingItLooselyStillWorks() {
        assertEquals("0123456789ABCDEFGHJKMNPQ", RecoveryKey.normalize(" o123 4567-89ab cdef ghjk-mnpq "))
        assertEquals("1111ABCDEFGHJKMNPQRSTVWX", RecoveryKey.normalize("ilLI-ABCD-EFGH-JKMN-PQRS-TVWX"))
    }

    @Test
    fun anythingElseIsNotAKey() {
        assertNull(RecoveryKey.normalize(""))
        assertNull(RecoveryKey.normalize("ABCD-EFGH"))
        assertNull(RecoveryKey.normalize("UUUU-ABCD-EFGH-JKMN-PQRS-TVWX"))
        assertNull(RecoveryKey.normalize("ABCD-EFGH-JKMN-PQRS-TVWX-YZ01-2345"))
    }
}
