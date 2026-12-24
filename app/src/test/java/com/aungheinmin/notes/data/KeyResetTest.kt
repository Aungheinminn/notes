package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class KeyResetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val prefs = context.getSharedPreferences("vault-reset", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    private val device = FakeDeviceLock()
    private val vault = testVault(prefs, device)
    private val phone = TestPhone(context, "reset.db".also { context.deleteDatabase(it) }, vault)
    private val sync = DriveSync(
        phone.backups,
        vault,
        context.getSharedPreferences("drive-reset", Context.MODE_PRIVATE).also { it.edit().clear().commit() },
        clock = { phone.now },
    )
    private val dao = phone.database.backupDao()

    @After
    fun close() {
        phone.database.close()
        context.deleteDatabase(phone.name)
    }

    private suspend fun lockedNote(body: String, doc: String?): Long {
        val id = phone.repository.createNote(DEFAULT_FOLDER_ID, body, doc)
        phone.repository.lock(listOf(id))
        return id
    }

    private fun opensNoteKey(private: PrivateKey, body: String): Boolean {
        val wrapped = body.removePrefix(Vault.SEALED_PREFIX).substringBefore('.')
        val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
        return runCatching {
            Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply { init(Cipher.DECRYPT_MODE, private, oaep) }
                .doFinal(decode(wrapped))
        }.isSuccess
    }

    private fun opensPrivateKey(unlockKey: ByteArray): Boolean =
        runCatching { aesOpen(SecretKeySpec(unlockKey, "AES"), decode(prefs.getString("private_key", null)!!)) }.isSuccess

    @Test
    fun resettingGivesEveryLockedNoteANewKeyAndTheVaultANewUnlockKey() = runBlocking {
        vault.savePin("1234")
        val id = lockedNote("Secret\nline", """{"rich":true}""")
        val before = dao.lockedNotes().single()
        val old = vault.keys()!!
        phone.now = 5_000

        assertTrue(sync.resetKey(drive, vault.keys()!!) is DriveOutcome.RecoveryKeyCreated)

        val after = dao.lockedNotes().single()
        assertNotEquals(before.body, after.body)
        assertNotEquals(before.doc, after.doc)
        assertFalse(opensNoteKey(old.privateKey, after.body))
        assertFalse(opensPrivateKey(old.unlockKey))
        assertNull(prefs.getString("retired_private_key", null))
        assertEquals(before.updatedAt, after.updatedAt)
        assertEquals(5_000, after.changedAt)

        vault.close()
        assertEquals(PinCheck.Right, vault.unlockWithPin("1234"))
        assertEquals("Secret\nline" to """{"rich":true}""", phone.repository.get(id)!!.let { it.body to it.doc })
        vault.close()
        device.passed = true
        assertTrue(vault.unlockWithPhone())
        assertEquals("Secret\nline", phone.repository.get(id)!!.body)
    }

    @Test
    fun aResetStoppedHalfwayStillOpensEveryNote() = runBlocking {
        vault.savePin("1234")
        val first = lockedNote("First", null)
        val second = lockedNote("Second", null)
        val rotation = vault.prepareRotate(vault.keys()!!)
        vault.commitRotate(rotation)
        val one = dao.lockedNotes().first { it.id == first }
        dao.writeSealed(one.id, rotation.rekey(one.body, one.doc)!!.body, null, one.changedAt)

        vault.close()
        assertEquals(PinCheck.Right, vault.unlockWithPin("1234"))
        assertEquals("First", phone.repository.get(first)!!.body)
        assertEquals("Second", phone.repository.get(second)!!.body)

        assertTrue(sync.resetKey(drive, vault.keys()!!) is DriveOutcome.RecoveryKeyCreated)
        assertNull(prefs.getString("retired_private_key", null))
        vault.close()
        assertEquals(PinCheck.Right, vault.unlockWithPin("1234"))
        assertEquals(setOf("First", "Second"), listOf(first, second).map { phone.repository.get(it)!!.body }.toSet())
    }

    @Test
    fun aResetWithoutAPinKeepsThePhoneLockWorking() = runBlocking {
        vault.savePin("1234")
        val id = lockedNote("Secret", null)
        assertTrue(vault.removePin())

        assertTrue(sync.resetKey(drive, vault.keys()!!) is DriveOutcome.RecoveryKeyCreated)

        assertFalse(vault.hasPin.value)
        vault.close()
        device.passed = true
        assertTrue(vault.unlockWithPhone())
        assertEquals("Secret", phone.repository.get(id)!!.body)
    }

    @Test
    fun aResetRefusesToGoAheadWithoutThePin() = runBlocking {
        vault.savePin("1234")
        lockedNote("Secret", null)
        val keys = vault.keys()!!
        val withoutPin = VaultKeys(keys.privateKey, keys.unlockKey, null, null)
        val keyBefore = vault.keyId

        assertThrows(IllegalStateException::class.java) { runBlocking { sync.resetKey(drive, withoutPin) } }

        assertEquals(keyBefore, vault.keyId)
    }
}
