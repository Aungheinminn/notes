package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class FakeDrive : DriveFiles {
    val files = mutableMapOf<String, ByteArray>()
    val written = mutableListOf<String>()

    override suspend fun read(name: String): ByteArray? = files[name]

    override suspend fun write(name: String, bytes: ByteArray, mimeType: String) {
        files[name] = bytes
        written += name
    }

    override suspend fun rename(from: String, to: String): Boolean {
        val bytes = files.remove(from) ?: return false
        files[to] = bytes
        return true
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class LockedBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val tree = FakeDriveTree()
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

        assertTrue(Backup.decode(drive.files[Backup.NAME]!!).notes.none { it.locked })
        val backup = Backup.decode(drive.files[Backup.LOCKED_NAME]!!)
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
    fun theLastBackupIsKeptOneStepBack() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "First")
        a.sync.backUp(drive)
        a.phone.now = 2_000
        a.repository.createNote(DEFAULT_FOLDER_ID, "Second")
        a.sync.backUp(drive)

        assertEquals(1, Backup.decode(drive.files[Backup.PREVIOUS_NAME]!!).notes.size)
        assertEquals(2, Backup.decode(drive.files[Backup.NAME]!!).notes.size)
        assertEquals(2_000L, a.sync.lastBackupAt)
    }

    @Test
    fun nothingIsUploadedTwice() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)
        drive.written.clear()

        val again = a.sync.backUp(drive, tree) as DriveOutcome.BackedUp
        assertFalse(again.upToDate)
        drive.written.clear()
        tree.writes = 0

        assertTrue((a.sync.backUp(drive, tree) as DriveOutcome.BackedUp).upToDate)
        assertTrue((a.sync.backUpLocked(drive) as DriveOutcome.LockedBackedUp).upToDate)
        assertEquals(emptyList<String>(), drive.written)
        assertEquals(0, tree.writes)
    }

    @Test
    fun aMissingFileIsUploadedAgainWithNoChangesHere() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)
        drive.written.clear()
        drive.files.remove(Backup.LOCKED_NAME)

        assertFalse((a.sync.backUp(drive) as DriveOutcome.BackedUp).upToDate)

        assertEquals(listOf(Backup.LOCKED_NAME), drive.written)
    }

    @Test
    fun lockedNotesOnlyLeavesTheRestAlone() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)
        assertEquals(LockedChanges.UNCHANGED, a.sync.lockedChanges.first())
        val syncedAt = a.sync.lastBackupAt
        drive.written.clear()
        a.phone.now = 2_000
        a.repository.createNote(DEFAULT_FOLDER_ID, "Not yet")
        assertEquals(LockedChanges.UNCHANGED, a.sync.lockedChanges.first())
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "Another secret")))
        assertEquals(LockedChanges.CHANGED, a.sync.lockedChanges.first())

        assertFalse((a.sync.backUpLocked(drive) as DriveOutcome.LockedBackedUp).upToDate)

        assertEquals(listOf(Backup.LOCKED_NAME), drive.written)
        assertEquals(LockedChanges.UNCHANGED, a.sync.lockedChanges.first())
        assertEquals(syncedAt, a.sync.lastBackupAt)
        assertEquals(2_000L, a.sync.lastLockedBackupAt)
        val next = a.sync.backUp(drive) as DriveOutcome.BackedUp
        assertTrue(next.lockedSame)
        assertEquals(listOf(Backup.LOCKED_NAME, Backup.NAME), drive.written)
    }

    @Test
    fun anUnlockedNoteIsAlwaysInOneOfTheFiles() = runBlocking {
        val a = phone("a")
        backedUpPhoneA(a)
        val secret = a.repository.notes(null, "", null, locked = true).first().single().id
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "Stays locked")))
        a.phone.now = 2_000
        a.repository.unlock(listOf(secret))

        a.sync.backUpLocked(drive)
        assertEquals(2, Backup.decode(drive.files[Backup.LOCKED_NAME]!!).notes.size)

        a.sync.backUp(drive)
        assertEquals(1, Backup.decode(drive.files[Backup.LOCKED_NAME]!!).notes.size)
        assertTrue(Backup.decode(drive.files[Backup.NAME]!!).notes.any { it.body == "A secret\nsunflower" })
    }

    @Test
    fun replacingFromLockedNotesAloneKeepsTheOtherNotes() = runBlocking {
        val a = phone("a")
        val code = backedUpPhoneA(a)
        drive.files.remove(Backup.NAME)
        drive.files.remove(Backup.PREVIOUS_NAME)
        val b = phone("b")
        b.repository.createNote(DEFAULT_FOLDER_ID, "Only on B")
        val asked = b.sync.restore(drive, RestoreMode.REPLACE) as DriveOutcome.NeedsKeyFromDrive
        b.sync.adopt(asked.keyFile, code, null)

        b.sync.restore(drive, RestoreMode.REPLACE)

        assertEquals(listOf("Only on B"), b.phone.notes().map { it.body })
        assertEquals(listOf("A secret\nsunflower"), b.lockedBodies())
    }

    @Test
    fun aPhoneWithoutLockedNotesLeavesAnotherPhonesInDrive() = runBlocking {
        backedUpPhoneA(phone("a"))
        val before = drive.files[Backup.LOCKED_NAME]!!.copyOf()
        val b = phone("b")
        b.repository.createNote(DEFAULT_FOLDER_ID, "From B")

        b.sync.backUp(drive)

        assertTrue(before.contentEquals(drive.files[Backup.LOCKED_NAME]!!))
    }

    @Test
    fun aBackupThatEndsAfterSigningOutLeavesNoTimes() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "First")
        val signsOutMidway = object : DriveFiles by drive {
            override suspend fun write(name: String, bytes: ByteArray, mimeType: String) {
                drive.write(name, bytes, mimeType)
                a.sync.forgetAccount()
            }
        }

        assertTrue(a.sync.backUp(signsOutMidway) is DriveOutcome.BackedUp)

        assertNull(a.sync.lastBackupAt)
    }
}
