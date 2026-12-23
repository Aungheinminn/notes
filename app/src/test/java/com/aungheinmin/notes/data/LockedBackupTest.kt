package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class FakeDrive : DriveFiles {
    val files = mutableMapOf<String, ByteArray>()

    override suspend fun read(name: String): ByteArray? = files[name]

    override suspend fun write(name: String, bytes: ByteArray, mimeType: String) {
        files[name] = bytes
    }

    override suspend fun replace(name: String, bytes: ByteArray, mimeType: String) {
        files[name] = bytes
    }

    override suspend fun deleteNamed(name: String) {
        files.remove(name)
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class LockedBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val phones = mutableListOf<Phone>()

    /** A phone with its own database, vault and Drive settings, all signed in to the same Google account. */
    private inner class Phone(name: String) {
        private val vaultPrefs = context.getSharedPreferences("vault-$name", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        private val drivePrefs = context.getSharedPreferences("drive-$name", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        val vault = testVault(vaultPrefs, FakeDeviceLock())
        val phone = TestPhone(context, "$name.db".also { context.deleteDatabase(it) }, vault)
        val sync = DriveSync(phone.backups, vault, drivePrefs, clock = { phone.now })
        val repository get() = phone.repository

        suspend fun lockedBodies(): List<String> = repository.notes(null, "", null, locked = true).first().map { it.body }
    }

    private fun phone(name: String) = Phone(name).also { phones += it }

    @After
    fun close() {
        phones.forEach {
            it.phone.database.close()
            context.deleteDatabase(it.phone.name)
        }
    }

    /** Phone A with a locked note, backed up along with a recovery key. Returns the key. */
    private suspend fun backedUpPhoneA(a: Phone): String {
        a.vault.savePin("1234")
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "A secret\nsunflower")))
        a.repository.createNote(DEFAULT_FOLDER_ID, "Groceries")
        assertEquals(DriveOutcome.NeedsRecoveryKey, a.sync.backUp(drive))
        val created = a.sync.createRecoveryKey(drive, a.vault.keys()!!) as DriveOutcome.RecoveryKeyCreated
        assertTrue(a.sync.backUp(drive) is DriveOutcome.BackedUp)
        return created.code
    }

    @Test
    fun lockedNotesLeaveThePhoneStillSealed() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)

        val backup = Backup.decode(drive.files[Backup.NAME]!!)
        val locked = backup.notes.single { it.locked }
        assertTrue(Vault.isSealed(locked.body))
        assertFalse(locked.body.contains("sunflower"))
        assertEquals(a.vault.keyId, backup.vaultKeyId)
        assertFalse(String(drive.files[VaultKeyFile.NAME]!!).contains("sunflower"))
    }

    @Test
    fun aNewPhoneOpensThemWithTheRecoveryKeyOnly() = runBlocking {
        val code = backedUpPhoneA(phone("a"))
        val b = phone("b")

        val asked = b.sync.restore(drive, RestoreMode.MERGE) as DriveOutcome.NeedsKeyFromDrive
        assertEquals(AdoptResult.WRONG_KEY, b.sync.adopt(asked.keyFile, RecoveryKey.generate(), null))
        assertFalse(b.vault.exists)

        assertEquals(AdoptResult.DONE, b.sync.adopt(asked.keyFile, code.lowercase(), null))
        assertTrue(b.sync.restore(drive, RestoreMode.MERGE) is DriveOutcome.Restored)

        assertEquals(listOf("A secret\nsunflower"), b.lockedBodies())
        b.vault.savePin("5678")
        b.vault.close()
        assertTrue(b.lockedBodies().isEmpty())
        assertEquals(PinCheck.Right, b.vault.unlockWithPin("5678"))
        assertEquals(listOf("A secret\nsunflower"), b.lockedBodies())
    }

    @Test
    fun aPhoneWithItsOwnLockedNotesMovesThemToTheSharedKey() = runBlocking {
        val code = backedUpPhoneA(phone("a"))
        val b = phone("b")
        b.vault.savePin("5678")
        b.repository.lock(listOf(b.repository.createNote(DEFAULT_FOLDER_ID, "B secret")))
        b.vault.close()

        val asked = b.sync.restore(drive, RestoreMode.MERGE) as DriveOutcome.NeedsKeyFromDrive
        assertEquals(AdoptResult.VAULT_CLOSED, b.sync.adopt(asked.keyFile, code, null))
        b.vault.unlockWithPin("5678")
        val keys = b.vault.keys()!!
        b.vault.close()
        assertEquals(AdoptResult.DONE, b.sync.adopt(asked.keyFile, code, keys))
        assertTrue(b.sync.restore(drive, RestoreMode.MERGE) is DriveOutcome.Restored)

        assertEquals(phones[0].vault.keyId, b.vault.keyId)
        assertEquals(PinCheck.Right, b.vault.unlockWithPin("5678"))
        assertEquals(setOf("A secret\nsunflower", "B secret"), b.lockedBodies().toSet())
        assertTrue(b.sync.backUp(drive) is DriveOutcome.BackedUp)
    }

    @Test
    fun anotherPhonesKeyInDriveIsNeverReplaced() = runBlocking {
        backedUpPhoneA(phone("a"))
        val keyFile = drive.files[VaultKeyFile.NAME]!!.copyOf()
        val b = phone("b")
        b.vault.savePin("5678")
        b.repository.lock(listOf(b.repository.createNote(DEFAULT_FOLDER_ID, "B secret")))

        assertTrue(b.sync.backUp(drive) is DriveOutcome.NeedsKeyFromDrive)
        assertTrue(b.sync.createRecoveryKey(drive, b.vault.keys()!!) is DriveOutcome.NeedsKeyFromDrive)
        assertTrue(keyFile.contentEquals(drive.files[VaultKeyFile.NAME]!!))
    }

    @Test
    fun resettingTheKeyLocksOutTheOldRecoveryKey() = runBlocking {
        val a = phone("a")
        val oldCode = backedUpPhoneA(a)
        val oldKeyId = a.vault.keyId

        val reset = a.sync.resetKey(drive, a.vault.keys()!!) as DriveOutcome.RecoveryKeyCreated
        assertTrue(a.sync.backUp(drive) is DriveOutcome.BackedUp)

        assertNotEquals(oldKeyId, a.vault.keyId)
        assertEquals(a.vault.keyId, VaultKeyFile.parse(String(drive.files.getValue(VaultKeyFile.NAME))).keyId)
        assertEquals(a.vault.keyId, Backup.decode(drive.files.getValue(Backup.NAME)).vaultKeyId)
        a.vault.close()
        assertEquals(PinCheck.Right, a.vault.unlockWithPin("1234"))
        assertEquals(listOf("A secret\nsunflower"), a.lockedBodies())

        val b = phone("b")
        val asked = b.sync.restore(drive, RestoreMode.MERGE) as DriveOutcome.NeedsKeyFromDrive
        assertEquals(AdoptResult.WRONG_KEY, b.sync.adopt(asked.keyFile, oldCode, null))
        assertEquals(AdoptResult.DONE, b.sync.adopt(asked.keyFile, reset.code, null))
        assertTrue(b.sync.restore(drive, RestoreMode.MERGE) is DriveOutcome.Restored)
        assertEquals(listOf("A secret\nsunflower"), b.lockedBodies())
    }

    @Test
    fun aPhoneStillOnTheOldKeyMovesToTheNewOne() = runBlocking {
        val a = phone("a")
        val oldCode = backedUpPhoneA(a)
        val b = phone("b")
        val first = b.sync.restore(drive, RestoreMode.MERGE) as DriveOutcome.NeedsKeyFromDrive
        b.sync.adopt(first.keyFile, oldCode, null)
        b.sync.restore(drive, RestoreMode.MERGE)
        b.vault.savePin("5678")
        b.repository.lock(listOf(b.repository.createNote(DEFAULT_FOLDER_ID, "B secret")))

        val reset = a.sync.resetKey(drive, a.vault.keys()!!) as DriveOutcome.RecoveryKeyCreated
        a.sync.backUp(drive)

        val asked = b.sync.backUp(drive) as DriveOutcome.NeedsKeyFromDrive
        assertEquals(AdoptResult.DONE, b.sync.adopt(asked.keyFile, reset.code, b.vault.keys()!!))
        assertEquals(a.vault.keyId, b.vault.keyId)
        assertEquals(setOf("A secret\nsunflower", "B secret"), b.lockedBodies().toSet())
    }

    @Test
    fun aResetKeyFileThatFailedToUploadGoesUpWithTheNextBackup() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)
        val oldFile = drive.files.getValue(VaultKeyFile.NAME).copyOf()
        val offline = object : DriveFiles by drive {
            override suspend fun replace(name: String, bytes: ByteArray, mimeType: String) = throw DriveException(503)
        }

        assertTrue(a.sync.resetKey(offline, a.vault.keys()!!) is DriveOutcome.RecoveryKeyCreated)
        assertTrue(oldFile.contentEquals(drive.files.getValue(VaultKeyFile.NAME)))
        a.sync.forgetAccount()
        assertTrue(a.sync.backUp(drive) is DriveOutcome.BackedUp)

        assertEquals(a.vault.keyId, VaultKeyFile.parse(String(drive.files.getValue(VaultKeyFile.NAME))).keyId)
    }

    @Test
    fun aBackupLeavesNoOlderCopyBehind() = runBlocking {
        val a = phone("a")
        drive.files[Backup.PREVIOUS_NAME] = byteArrayOf(1)
        a.repository.createNote(DEFAULT_FOLDER_ID, "First")
        a.sync.backUp(drive)
        a.phone.now = 2_000
        a.repository.createNote(DEFAULT_FOLDER_ID, "Second")
        a.sync.backUp(drive)

        assertEquals(setOf(Backup.NAME), drive.files.keys)
        assertEquals(2, Backup.decode(drive.files[Backup.NAME]!!).notes.size)
        assertEquals(2_000L, a.sync.lastBackupAt)
    }

    @Test
    fun aSwappedPublicKeyInTheKeyFileIsRefused() = runBlocking {
        val code = backedUpPhoneA(phone("a"))
        val stranger = phone("stranger").also { it.vault.savePin("0000") }
        val original = String(drive.files.getValue(VaultKeyFile.NAME))
        val strangerPublic = org.json.JSONObject(stranger.vault.exportKey(stranger.vault.keys()!!, RecoveryKey.generate())).getString("publicKey")
        val swapped = org.json.JSONObject(original).put("publicKey", strangerPublic).toString()
        val b = phone("b")

        assertEquals(AdoptResult.WRONG_KEY, b.sync.adopt(swapped, code, null))
        assertFalse(b.vault.exists)
    }

    @Test
    fun aKeyFileWhoseTwoKeysDontBelongTogetherIsRefused() = runBlocking {
        val a = phone("a")
        a.vault.savePin("1234")
        val stranger = phone("stranger").also { it.vault.savePin("0000") }
        val strangerPublic = org.json.JSONObject(stranger.vault.exportKey(stranger.vault.keys()!!, RecoveryKey.generate())).getString("publicKey")
        val code = RecoveryKey.generate()
        val mismatched = VaultKeyFile.create(strangerPublic, a.vault.keys()!!.privateKey.encoded, code)
        val b = phone("b")

        assertThrows(VaultKeyFileException::class.java) { runBlocking { b.sync.adopt(mismatched, code, null) } }
        assertFalse(b.vault.exists)
    }

    @Test
    fun anOldFormatKeyFileIsReplacedByANewRecoveryKey() = runBlocking {
        val a = phone("a")
        a.vault.savePin("1234")
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "Secret")))
        drive.files[VaultKeyFile.NAME] = """{"format":1,"publicKey":"x","kdf":"PBKDF2WithHmacSHA256","iterations":1,"salt":"","privateKey":""}""".toByteArray()

        assertEquals(DriveOutcome.NeedsRecoveryKey, a.sync.backUp(drive))
        assertTrue(a.sync.createRecoveryKey(drive, a.vault.keys()!!) is DriveOutcome.RecoveryKeyCreated)
        assertEquals(a.vault.keyId, VaultKeyFile.parse(String(drive.files.getValue(VaultKeyFile.NAME))).keyId)
    }

    @Test
    fun aBackupThatEndsAfterSigningOutLeavesNoTimes() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "First")
        val signsOutMidway = object : DriveFiles by drive {
            override suspend fun replace(name: String, bytes: ByteArray, mimeType: String) {
                drive.replace(name, bytes, mimeType)
                a.sync.forgetAccount()
            }
        }

        assertTrue(a.sync.backUp(signsOutMidway) is DriveOutcome.BackedUp)

        assertNull(a.sync.lastBackupAt)
    }
}
