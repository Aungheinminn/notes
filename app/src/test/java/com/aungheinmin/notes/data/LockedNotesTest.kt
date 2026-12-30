package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class LockedNotesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: NotesDatabase
    private lateinit var repository: NotesRepository
    private val vaultPrefs = context.getSharedPreferences("locked-notes-test", Context.MODE_PRIVATE)
    private val device = FakeDeviceLock()
    private lateinit var vault: Vault

    @Before
    fun open() {
        context.deleteDatabase(NotesDatabase.NAME)
        database = NotesDatabase.create(context)
        vaultPrefs.edit().clear().commit()
        vault = testVault(vaultPrefs, device)
        vault.savePin("1234")
        repository = NotesRepository(database, CoroutineScope(Dispatchers.Unconfined), vault) { 1_000L }
    }

    @After
    fun close() {
        database.close()
        context.deleteDatabase(NotesDatabase.NAME)
    }

    private suspend fun bodies(folderId: Long? = null, query: String = "", labelId: Long? = null, locked: Boolean = false) =
        repository.notes(folderId, query, labelId, locked).first().map { it.body }

    @Test
    fun aPriorityNoteLeavesTheListWhileLocked() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Wanted")
        repository.setPriority(id, true)

        repository.setLocked(listOf(id), true)
        assertEquals(0, repository.priorityCount().first())
        assertEquals(emptyList<Note>(), repository.notes(null, "", priority = true).first())

        vault.unlockWithPin("1234")
        repository.setLocked(listOf(id), false)
        assertEquals(listOf("Wanted"), repository.notes(null, "", priority = true).first().map { it.body })
    }

    @Test
    fun aBudgetIsKeptThroughLocking() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        repository.setBudget(id, 500)
        repository.setLocked(listOf(id), true)
        assertEquals(500L, database.noteDao().get(id)!!.budget)

        vault.unlockWithPin("1234")
        repository.setLocked(listOf(id), false)
        assertEquals(500L, repository.get(id)!!.budget)
    }

    @Test
    fun aLockedNoteIsHiddenFromEveryListCountAndSearch() = runBlocking {
        val folder = repository.createFolder("Personal")
        val label = repository.createLabel("Home")!!
        val secret = repository.createNote(folder, "Bank PIN\nsunflower", locked = false)
        repository.createNote(folder, "Groceries")
        repository.setLabel(secret, label, true)
        repository.setColor(listOf(secret), NoteColor.RED)

        repository.setLocked(listOf(secret), true)

        assertEquals(listOf("Groceries"), bodies())
        assertEquals(listOf("Groceries"), bodies(folder))
        assertEquals(emptyList<String>(), bodies(query = "sunflower"))
        assertEquals(emptyList<String>(), bodies(labelId = label))
        assertEquals(1, repository.noteCount().first())
        assertEquals(1, repository.folderSummaries().first().single { it.id == folder }.noteCount)
        assertEquals(0, repository.labelSummaries().first().single().noteCount)
        assertTrue(repository.colorCounts().first().all { (_, count) -> count == 0 })
    }

    @Test
    fun onlyTheLockedListShowsLockedNotesAndSearchesThem() = runBlocking {
        val secret = repository.createNote(DEFAULT_FOLDER_ID, "Bank PIN\nsunflower")
        repository.createNote(DEFAULT_FOLDER_ID, "Groceries")
        repository.setLocked(listOf(secret), true)

        assertEquals(listOf("Bank PIN\nsunflower"), bodies(locked = true))
        assertEquals(listOf("Bank PIN\nsunflower"), bodies(query = "sunflower", locked = true))
    }

    @Test
    fun unlockingPutsTheNoteBackInItsFolder() = runBlocking {
        val folder = repository.createFolder("Work")
        val id = repository.createNote(folder, "Plan")
        repository.setLocked(listOf(id), true)

        repository.setLocked(listOf(id), false)

        assertEquals(listOf("Plan"), bodies(folder))
        assertEquals(emptyList<String>(), bodies(locked = true))
    }

    @Test
    fun aNoteStartedInTheLockedListIsLockedFromItsFirstSave() = runBlocking {
        val draft = repository.draft("locked", null, DEFAULT_FOLDER_ID, locked = true)
        draft.save("Diary", null)

        assertEquals(emptyList<String>(), bodies())
        assertEquals(listOf("Diary"), bodies(locked = true))
    }

    @Test
    fun aLockedNoteIsStoredSealedAndReadableOnlyWhileTheVaultIsOpen() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Bank PIN\nsunflower")
        vault.close()

        repository.lock(listOf(id))

        val stored = database.noteDao().get(id)!!
        assertTrue(Vault.isSealed(stored.body))
        assertFalse(stored.body.contains("sunflower"))
        assertEquals(emptyList<String>(), bodies(locked = true))
        assertNull(repository.get(id))

        vault.unlockWithPin("1234")
        assertEquals(listOf("Bank PIN\nsunflower"), bodies(locked = true))
        assertEquals("Bank PIN\nsunflower", repository.get(id)?.body)
    }

    @Test
    fun editsToALockedNoteStaySealed() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Diary")
        repository.lock(listOf(id))

        repository.saveContent(id, "Diary\nToday", null)

        assertFalse(database.noteDao().get(id)!!.body.contains("Today"))
        assertEquals("Diary\nToday", repository.get(id)?.body)
        vault.close()
        repository.saveContent(id, "Overwritten while closed", null)
        repository.discard(id)
        vault.unlockWithPin("1234")
        assertEquals("Diary\nToday", repository.get(id)?.body)
    }

    @Test
    fun undoingALockPutsTheNoteBackAsItWas() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        vault.close()

        repository.undoLock(repository.lock(listOf(id)))

        assertEquals(listOf("Plan"), bodies())
    }

    @Test
    fun aDeletedLockedNoteStaysLockedWhenRestored() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Secret")
        repository.setLocked(listOf(id), true)
        repository.delete(listOf(id))
        assertTrue(repository.deleted().first().single().locked)

        repository.restore(listOf(id))

        assertEquals(emptyList<String>(), bodies())
        assertEquals(listOf("Secret"), bodies(locked = true))
    }
}
