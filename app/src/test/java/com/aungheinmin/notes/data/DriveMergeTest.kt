package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class DriveMergeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val phones = mutableListOf<Phone>()

    private inner class Phone(name: String) {
        val vault = testVault(prefs("vault-merge-$name"), FakeDeviceLock())
        val phone = TestPhone(context, "merge-$name.db".also { context.deleteDatabase(it) }, vault)
        val sync = DriveSync(phone.backups, vault, prefs("drive-merge-$name"), clock = { phone.now })
        val repository get() = phone.repository

        suspend fun bodies(): Set<String> = phone.notes().map { it.body }.toSet()

        suspend fun lockedBodies(): List<String> = repository.notes(null, "", null, locked = true).first().map { it.body }
    }

    private fun prefs(name: String) =
        context.getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    private fun phone(name: String) = Phone(name).also { phones += it }

    private fun driveBodies(): Set<String> = Backup.decode(drive.files.getValue(Backup.NAME)).notes.map { it.body }.toSet()

    @After
    fun close() {
        phones.forEach {
            it.phone.database.close()
            context.deleteDatabase(it.phone.name)
        }
    }

    @Test
    fun backingUpKeepsAnotherPhonesNotes() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "From A")
        a.sync.backUp(drive)
        val b = phone("b")
        b.phone.now = 2_000
        b.repository.createNote(DEFAULT_FOLDER_ID, "From B")

        val backedUp = b.sync.backUp(drive) as DriveOutcome.BackedUp

        assertEquals(1, backedUp.fromDrive!!.added)
        assertFalse(backedUp.upToDate)
        assertEquals(setOf("From A", "From B"), driveBodies())
        assertEquals(setOf("From A", "From B"), b.bodies())
        assertNull((b.sync.backUp(drive) as DriveOutcome.BackedUp).fromDrive)
    }

    @Test
    fun whatThisPhoneDeletedForGoodStaysDeleted() = runBlocking {
        val a = phone("a")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        val work = a.repository.createFolder("Work")
        a.sync.backUp(drive)
        a.phone.now = 2_000
        a.repository.delete(listOf(old))
        a.repository.deleteForever(listOf(old))
        a.repository.deleteFolder(work)

        val backedUp = a.sync.backUp(drive) as DriveOutcome.BackedUp

        assertNull(backedUp.fromDrive)
        assertEquals(setOf("Keep"), a.bodies())
        assertEquals(setOf("Keep"), driveBodies())
        assertTrue(a.phone.folders().none { it.name == "Work" })
        assertTrue(Backup.decode(drive.files.getValue(Backup.NAME)).folders.none { it.name == "Work" })
    }

    @Test
    fun signingOutAndInAgainDoesNotCopyNotesEditedSince() = runBlocking {
        for (restore in listOf(false, true)) {
            val a = phone("signed-out-$restore")
            val note = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
            a.repository.setPinned(note, true)
            a.sync.backUp(drive)
            a.sync.forgetAccount()
            a.sync.forgetAccount()
            a.phone.now = 2_000
            a.repository.saveContent(note, "Plan v2", null)

            if (restore) a.sync.restore(drive, RestoreMode.MERGE) else a.sync.backUp(drive)

            assertEquals(listOf("Plan v2"), a.phone.notes().map { it.body })
            drive.files.clear()
        }
    }

    @Test
    fun thisPhonesOwnUploadsAreNotTakenForChanges() = runBlocking {
        val a = phone("a")
        a.vault.savePin("1234")
        val note = a.repository.createNote(DEFAULT_FOLDER_ID, "Soon secret")
        a.sync.createRecoveryKey(drive, a.vault.keys()!!)
        a.sync.backUp(drive)
        a.phone.now = 2_000
        a.repository.lock(listOf(note))
        a.sync.backUpLocked(drive)
        a.phone.now = 3_000
        a.repository.unlock(listOf(note))

        val backedUp = a.sync.backUp(drive) as DriveOutcome.BackedUp

        assertNull(backedUp.fromDrive)
        assertEquals(setOf("Soon secret"), a.bodies())
        assertEquals(emptyList<String>(), a.lockedBodies())
    }

    @Test
    fun aPhoneOnTheSameKeyKeepsTheOtherPhonesLockedNotes() = runBlocking {
        val a = phone("a")
        a.vault.savePin("1234")
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "A secret")))
        val code = (a.sync.createRecoveryKey(drive, a.vault.keys()!!) as DriveOutcome.RecoveryKeyCreated).code
        a.sync.backUp(drive)
        val b = phone("b")
        val asked = b.sync.restore(drive, RestoreMode.MERGE) as DriveOutcome.NeedsKeyFromDrive
        assertEquals(AdoptResult.DONE, b.sync.adopt(asked.keyFile, code, null))
        b.phone.now = 2_000
        b.repository.createNote(DEFAULT_FOLDER_ID, "From B")

        val backedUp = b.sync.backUp(drive) as DriveOutcome.BackedUp

        assertEquals(1, backedUp.fromDrive!!.added)
        assertEquals(listOf("A secret"), b.lockedBodies())
        assertEquals(1, Backup.decode(drive.files.getValue(Backup.LOCKED_NAME)).notes.size)
    }

    @Test
    fun lockedNotesForAnotherKeyAreNotBroughtIn() = runBlocking {
        val a = phone("a")
        a.vault.savePin("1234")
        a.repository.lock(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "A secret")))
        a.sync.createRecoveryKey(drive, a.vault.keys()!!)
        a.sync.backUp(drive)
        val b = phone("b")
        b.repository.createNote(DEFAULT_FOLDER_ID, "From B")

        assertTrue(b.sync.backUp(drive) is DriveOutcome.BackedUp)

        assertTrue(b.phone.database.backupDao().lockedNotes().isEmpty())
        assertNotNull(drive.files[Backup.LOCKED_NAME])
    }

    private inner class Auto(name: String) {
        val p = phone(name)
        val account = MutableStateFlow<AccountState>(AccountState.SignedIn(null, "me@example.com", null))
        var token: DriveToken = DriveToken.Granted("t")
        var files: DriveFiles = drive
        val tokensAsked = mutableListOf<String>()
        val auto = AutoBackup(p.sync, account, { tokensAsked += it; token }) {
            object : DriveClient, DriveFiles by files, DriveTree by FakeDriveTree() {}
        }
    }

    @Test
    fun automaticBackupDoesNothingWhileSignedOut() = runBlocking {
        val a = Auto("auto-out")
        a.account.value = AccountState.SignedOut

        assertEquals(AutoBackup.Result.SKIPPED, a.auto.run())
        assertTrue(a.tokensAsked.isEmpty())
    }

    @Test
    fun automaticBackupBacksUpLikeBackUpNow() = runBlocking {
        val a = Auto("auto-ok")
        a.p.repository.createNote(DEFAULT_FOLDER_ID, "Daily")

        assertEquals(AutoBackup.Result.DONE, a.auto.run())

        assertEquals(listOf("me@example.com"), a.tokensAsked)
        assertEquals(setOf("Daily"), driveBodies())
        assertNotNull(a.p.sync.status.value.lastBackupAt)
    }

    @Test
    fun automaticBackupPausesWhenItNeedsThePersonUntilABackupGoesThrough() = runBlocking {
        val a = Auto("auto-pause")
        a.token = DriveToken.NeedsPerson
        assertEquals(AutoBackup.Result.PAUSED, a.auto.run())
        assertTrue(a.p.sync.status.value.autoPaused)

        a.files = object : DriveFiles by drive {
            override suspend fun read(name: String): ByteArray? = throw DriveException(401)
        }
        a.token = DriveToken.Granted("t")
        assertEquals(AutoBackup.Result.PAUSED, a.auto.run())

        a.files = drive
        assertEquals(AutoBackup.Result.DONE, a.auto.run())
        assertFalse(a.p.sync.status.value.autoPaused)
    }

    @Test
    fun automaticBackupPausesWhenARecoveryKeyIsNeeded() = runBlocking {
        val a = Auto("auto-key")
        a.p.vault.savePin("1234")
        a.p.repository.lock(listOf(a.p.repository.createNote(DEFAULT_FOLDER_ID, "Secret")))

        assertEquals(AutoBackup.Result.PAUSED, a.auto.run())
        assertNull(drive.files[Backup.LOCKED_NAME])
    }

    @Test
    fun automaticBackupTriesAgainWhenOffline() = runBlocking {
        val a = Auto("auto-offline")
        a.files = object : DriveFiles by drive {
            override suspend fun read(name: String): ByteArray? = throw IOException("offline")
        }

        assertEquals(AutoBackup.Result.RETRY, a.auto.run())
        assertFalse(a.p.sync.status.value.autoPaused)
    }

    @Test
    fun signingOutClearsThePause() = runBlocking {
        val a = Auto("auto-signout")
        a.token = DriveToken.NeedsPerson
        a.auto.run()

        a.p.sync.forgetAccount()

        assertFalse(a.p.sync.status.value.autoPaused)
    }
}
