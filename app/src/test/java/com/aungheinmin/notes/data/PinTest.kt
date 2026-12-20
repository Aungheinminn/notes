package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest

/** Stands in for the Keystore key that only opens after the phone's lock was passed. */
class FakeDeviceLock(override var available: Boolean = true) : DeviceLock {
    var passed = false

    override fun wrap(secret: ByteArray): ByteArray? = if (available) secret.reversedArray() else null
    override fun unwrap(wrapped: ByteArray): ByteArray? = if (passed) wrapped.reversedArray() else null
}

// Robolectric has no Android Keystore, so a plain digest stands in for the Keystore-keyed MAC.
fun testVault(prefs: android.content.SharedPreferences, device: DeviceLock = FakeDeviceLock()) =
    Vault(prefs, { MessageDigest.getInstance("SHA-256").digest(it) }, device)

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class PinTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("vault-test", Context.MODE_PRIVATE)
    private val device = FakeDeviceLock()

    private fun vault() = testVault(prefs, device)

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun theFirstPinMakesTheVault() {
        val vault = vault()
        assertFalse(vault.exists)
        assertFalse(vault.hasPin.value)

        vault.savePin("1234")
        vault.close()

        assertTrue(vault.exists)
        assertTrue(vault().hasPin.value)
        assertEquals(PinCheck.Right, vault().unlockWithPin("1234"))
        assertEquals(PinCheck.Wrong(PIN_TRIES - 1), vault().unlockWithPin("4321"))
    }

    @Test
    fun storesNeitherThePinNorAnyNoteText() {
        val vault = vault()
        vault.savePin("1234")
        val sealed = vault.seal("Bank PIN 1234", null)

        assertFalse(prefs.all.values.any { it.toString().contains("1234") })
        assertFalse(sealed.body.contains("Bank"))
    }

    @Test
    fun sealsWhileClosedAndOpensOnlyWithThePin() {
        vault().savePin("1234")
        val closed = vault()
        val sealed = closed.seal("Diary\nDear diary", """{"v":1}""")
        assertNull(closed.open(sealed.body, sealed.doc))

        closed.unlockWithPin("1234")

        assertEquals("Diary\nDear diary" to """{"v":1}""", closed.open(sealed.body, sealed.doc))
        closed.close()
        assertNull(closed.open(sealed.body, sealed.doc))
    }

    @Test
    fun runsOutOfTriesAndRemembersItAcrossRestarts() {
        vault().savePin("1234")
        repeat(PIN_TRIES - 1) { vault().unlockWithPin("0000") }

        assertEquals(PinCheck.OutOfTries, vault().unlockWithPin("0000"))
        assertEquals(PinCheck.OutOfTries, vault().unlockWithPin("1234"))
        assertFalse(vault().isOpen)
    }

    @Test
    fun forgotPinOpensWithThePhoneLockOnlyToSetANewPin() {
        val first = vault()
        first.savePin("1234")
        val sealed = first.seal("Secret", null)
        repeat(PIN_TRIES) { vault().unlockWithPin("0000") }

        val reset = vault()
        assertFalse(reset.unlockWithPhone())
        device.passed = true
        assertTrue(reset.unlockWithPhone())
        reset.savePin("5678")
        reset.close()

        val later = vault()
        assertEquals(PinCheck.Right, later.unlockWithPin("5678"))
        assertEquals("Secret" to null, later.open(sealed.body, sealed.doc))
    }

    @Test
    fun removingThePinKeepsNotesSealedForThePhoneLock() {
        val vault = vault()
        vault.savePin("1234")
        val sealed = vault.seal("Secret", null)

        assertTrue(vault.removePin())
        vault.close()

        assertFalse(vault().hasPin.value)
        val noPin = vault()
        assertNull(noPin.open(sealed.body, sealed.doc))
        device.passed = true
        assertTrue(noPin.unlockWithPhone())
        assertNotNull(noPin.open(sealed.body, sealed.doc))
    }

    @Test
    fun thePinStaysWhenThePhoneHasNoScreenLock() {
        device.available = false
        val vault = vault()
        vault.savePin("1234")

        assertFalse(vault.removePin())
        assertTrue(vault().hasPin.value)
    }

    @Test
    fun createAsksForTheNewPinTwice() {
        val vault = vault()
        val flow = PinFlow(PinMode.CREATE)
        assertEquals(PinStep.NEW, flow.current)

        val (confirm, first) = flow.submit("2468", vault::unlockWithPin)
        assertEquals(PinResult.Next, first)
        assertEquals(PinStep.CONFIRM, confirm.current)

        val (_, done) = confirm.submit("2468", vault::unlockWithPin)
        assertEquals(PinResult.Done("2468"), done)
    }

    @Test
    fun aMismatchedConfirmGoesBackToTheNewPin() {
        val vault = vault()
        val (confirm, _) = PinFlow(PinMode.RESET).submit("2468", vault::unlockWithPin)

        val (again, result) = confirm.submit("1357", vault::unlockWithPin)

        assertEquals(PinResult.Mismatch, result)
        assertEquals(PinStep.NEW, again.current)
    }

    @Test
    fun changeChecksTheCurrentPinFirst() {
        val vault = vault()
        vault.savePin("1234")
        vault.close()
        val start = PinFlow(PinMode.CHANGE)

        val (same, wrong) = start.submit("0000", vault::unlockWithPin)
        assertEquals(PinResult.Wrong(PIN_TRIES - 1), wrong)
        assertEquals(PinStep.CURRENT, same.current)

        val (new, right) = start.submit("1234", vault::unlockWithPin)
        assertEquals(PinResult.Next, right)
        val (confirm, _) = new.submit("5678", vault::unlockWithPin)
        assertEquals(PinResult.Done("5678"), confirm.submit("5678", vault::unlockWithPin).second)
    }
}
