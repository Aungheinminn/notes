package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One phone's database, with its own clock. */
class TestPhone(context: Context, val name: String, vault: Vault? = null) {
    var now = 1_000L
    val database = NotesDatabase.create(context, name)
    val repository = NotesRepository(database, CoroutineScope(Dispatchers.Unconfined), vault) { now }
    val backups = Backups(database) { now }

    suspend fun notes(folderId: Long? = null): List<Note> = repository.notes(folderId, "").first()

    suspend fun deleted(): List<Note> = repository.deleted().first()

    suspend fun folders(): List<FolderSummary> = repository.folderSummaries().first()

    suspend fun labelsOf(noteId: Long): List<String> = repository.noteLabels().first()[noteId].orEmpty().map { it.name }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class BackupMergeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val phones = mutableListOf<TestPhone>()

    private fun phone(name: String) = TestPhone(context, name.also { context.deleteDatabase(it) }).also { phones += it }

    @After
    fun close() {
        phones.forEach {
            it.database.close()
            context.deleteDatabase(it.name)
        }
    }

    @Test
    fun priorityComesBackFromABackupAndSurvivesOneWithoutIt() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Wanted")
        a.repository.setPriority(id, true)
        val backup = Backup.decode(a.backups.snapshot(null).encode())

        a.repository.setPriority(id, false)
        a.backups.restore(backup, RestoreMode.REPLACE, lastSyncAt = 0)
        assertTrue(a.notes().single().priority)

        val older = backup.copy(notes = backup.notes.map { it.copy(body = "Edited", changedAt = 9_000, priority = null) })
        a.backups.restore(older, RestoreMode.MERGE, lastSyncAt = 5_000)
        assertEquals("Edited", a.notes().single().body)
        assertTrue(a.notes().single().priority)
    }

    @Test
    fun aBudgetComesBackFromABackupAndSurvivesOneWithoutIt() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Bagan trip")
        a.repository.setBudget(id, 30_000_000)
        val backup = Backup.decode(a.backups.snapshot(null).encode())
        assertEquals(30_000_000L, backup.notes.single().budget)

        a.repository.setBudget(id, 0)
        a.backups.restore(backup, RestoreMode.REPLACE, lastSyncAt = 0)
        assertEquals(30_000_000L, a.notes().single().budget)

        val older = backup.copy(notes = backup.notes.map { it.copy(body = "Edited", changedAt = 9_000, budget = null) })
        a.backups.restore(older, RestoreMode.MERGE, lastSyncAt = 5_000)
        assertEquals("Edited", a.notes().single().body)
        assertEquals(30_000_000L, a.notes().single().budget)

        // Written even as 0, so taking a budget off isn't read as not knowing about it.
        val removed = Backup.parse(backup.copy(notes = older.notes.map { it.copy(changedAt = 9_500, budget = 0) }).toJson())
        assertEquals(0L, removed.notes.single().budget)
        a.backups.restore(removed, RestoreMode.MERGE, lastSyncAt = 9_000)
        assertEquals(0L, a.notes().single().budget)
    }

    @Test
    fun aBudgetSetOnOnePhoneJoinsATextEditOnTheOther() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, lastSyncAt = 0)

        a.now = 3_000
        a.repository.saveContent(id, "Trip\nHotel", null)
        b.now = 4_000
        b.repository.setBudget(b.notes().single().id, 500)
        a.backups.restore(b.backups.snapshot(null), RestoreMode.MERGE, lastSyncAt = 2_000)

        val note = a.notes().single()
        assertEquals("Trip\nHotel" to 500L, note.body to note.budget)
    }

    @Test
    fun anEmptyPhoneGetsEverythingButTheBackupsDeletedNotes() = runBlocking {
        val a = phone("a.db")
        val work = a.repository.createFolder("Work")
        val home = a.repository.createLabel("Home")!!
        val plan = a.repository.createNote(work, "Plan\nsteps")
        a.repository.setPinned(plan, true)
        a.repository.setColor(listOf(plan), NoteColor.BLUE)
        a.repository.setLabel(plan, home, true)
        a.repository.createNote(DEFAULT_FOLDER_ID, "Groceries")
        a.repository.delete(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "Old")))

        val b = phone("b.db")
        val summary = b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, lastSyncAt = 0)

        assertEquals(RestoreSummary(added = 2, updated = 0, conflicts = 0), summary)
        val bWork = b.folders().single { it.name == "Work" }.id
        val copied = b.notes(bWork).single()
        assertEquals("Plan\nsteps", copied.body)
        assertTrue(copied.pinned)
        assertEquals(NoteColor.BLUE.ordinal, copied.color)
        assertEquals(listOf("Home"), b.labelsOf(copied.id))
        assertEquals(listOf("Groceries"), b.notes(DEFAULT_FOLDER_ID).map { it.body })
        assertTrue(b.deleted().isEmpty())
    }

    @Test
    fun restoringTwiceAddsNothing() = runBlocking {
        val a = phone("a.db")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val b = phone("b.db")
        val backup = a.backups.snapshot(null)

        b.backups.restore(backup, RestoreMode.MERGE, 0)
        val again = b.backups.restore(backup, RestoreMode.MERGE, 0)

        assertEquals(RestoreSummary(0, 0, 0), again)
        assertEquals(1, b.notes().size)
    }

    @Test
    fun theLaterChangeWinsEvenWhenItIsNotTheText() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)
        val synced = b.now

        b.now = 2_000
        val onB = b.notes().single().id
        b.repository.setPinned(onB, true)
        a.backups.restore(b.backups.snapshot(null), RestoreMode.MERGE, synced)

        assertTrue(a.repository.get(id)!!.pinned)
        assertEquals(1, a.notes().size)
    }

    @Test
    fun anOlderCopyInTheBackupDoesNotUndoALaterEdit() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val old = a.backups.snapshot(null)

        a.now = 2_000
        a.repository.saveContent(id, "Plan v2", null)
        val summary = a.backups.restore(old, RestoreMode.MERGE, lastSyncAt = 1_500)

        assertEquals(RestoreSummary(0, 0, 0), summary)
        assertEquals("Plan v2", a.repository.get(id)!!.body)
    }

    @Test
    fun editsOnBothPhonesKeepBothTexts() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)
        val synced = 1_000L

        a.now = 2_000
        a.repository.saveContent(id, "Plan from A", null)
        b.now = 3_000
        b.repository.saveContent(b.notes().single().id, "Plan from B", null)
        val summary = a.backups.restore(b.backups.snapshot(null), RestoreMode.MERGE, synced)

        assertEquals(RestoreSummary(0, 1, 1), summary)
        assertEquals(setOf("Plan from A", "Plan from B"), a.notes().map { it.body }.toSet())
        assertEquals("Plan from B", a.repository.get(id)!!.body)
    }

    @Test
    fun pinningOnOnePhoneAndEditingOnTheOtherAddsNoCopy() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)

        a.now = 3_000
        a.repository.setPinned(id, true)
        b.now = 2_000
        b.repository.saveContent(b.notes().single().id, "Plan from B", null)
        val summary = a.backups.restore(b.backups.snapshot(null), RestoreMode.MERGE, lastSyncAt = 1_000)

        assertEquals(RestoreSummary(added = 0, updated = 1, conflicts = 0), summary)
        val note = a.notes().single()
        assertEquals("Plan from B", note.body)
        assertTrue(note.pinned)
        assertEquals(2_000L, note.updatedAt)
    }

    @Test
    fun versionsThatReadTheSameAreNotKeptAsTwoNotes() = runBlocking {
        val versions = listOf(
            Triple("Plan\nsteps", null, "Plan\nsteps \n\n" to null),
            Triple(
                "Plan",
                """{"v":1,"blocks":[{"text":"Plan","marks":[[0,4,1]]}]}""",
                "Plan" to """{"blocks":[{"marks":[[0,4,1]],"text":"Plan"}], "v":1}""",
            ),
        )
        versions.forEachIndexed { i, (body, doc, other) ->
            val a = phone("same-a$i.db")
            val id = a.repository.createNote(DEFAULT_FOLDER_ID, body, doc)
            a.repository.setPinned(id, true)
            val old = a.backups.snapshot(null)
            a.now = 2_000
            a.repository.saveContent(id, other.first, other.second)

            val summary = a.backups.restore(old, RestoreMode.MERGE, lastSyncAt = 0)

            assertEquals(RestoreSummary(0, 0, 0), summary)
            assertEquals(listOf(other.first), a.notes().map { it.body })
        }
    }

    @Test
    fun aVersionWithOtherFormattingIsStillKept() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val old = a.backups.snapshot(null)
        a.now = 2_000
        a.repository.saveContent(id, "Plan", """{"v":1,"blocks":[{"text":"Plan","marks":[[0,4,1]]}]}""")

        assertEquals(1, a.backups.restore(old, RestoreMode.MERGE, lastSyncAt = 0).conflicts)
        assertEquals(2, a.notes().size)
    }

    @Test
    fun aDeleteOnOnePhoneReachesTheOther() = runBlocking {
        val a = phone("a.db")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)

        a.now = 2_000
        a.repository.delete(listOf(id))
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 1_000)

        assertTrue(b.notes().isEmpty())
        assertEquals(listOf("Plan"), b.deleted().map { it.body })
    }

    @Test
    fun foldersAndLabelsWithTheSameNameAreJoinedUp() = runBlocking {
        val a = phone("a.db")
        val aWork = a.repository.createFolder("Work")
        val aHome = a.repository.createLabel("Home")!!
        val note = a.repository.createNote(aWork, "Plan")
        a.repository.setLabel(note, aHome, true)
        val b = phone("b.db")
        val bWork = b.repository.createFolder("work")
        b.repository.createLabel("HOME")

        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)

        assertEquals(listOf("Notes", "work"), b.folders().map { it.name })
        assertEquals(listOf("Plan"), b.notes(bWork).map { it.body })
        assertEquals(listOf("HOME"), b.labelsOf(b.notes(bWork).single().id))
        val again = b.backups.snapshot(null)
        assertEquals(a.backups.snapshot(null).folders.map { it.uid }.toSet(), again.folders.map { it.uid }.toSet())
    }

    @Test
    fun replaceMakesThePhoneMatchTheBackup() = runBlocking {
        val a = phone("a.db")
        a.repository.createFolder("Work")
        a.repository.createNote(DEFAULT_FOLDER_ID, "From A")
        a.repository.delete(listOf(a.repository.createNote(DEFAULT_FOLDER_ID, "Trashed on A")))
        val b = phone("b.db")
        b.repository.createFolder("Only on B")
        b.repository.createNote(DEFAULT_FOLDER_ID, "Only on B")

        b.backups.restore(a.backups.snapshot(null), RestoreMode.REPLACE, 0)

        assertEquals(listOf("Notes", "Work"), b.folders().map { it.name })
        assertEquals(listOf("From A"), b.notes().map { it.body })
        assertEquals(listOf("Trashed on A"), b.deleted().map { it.body })
    }
}
