package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class NotesRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: NotesDatabase
    private lateinit var repository: NotesRepository
    private var now = 1_000L

    @Before
    fun open() {
        context.deleteDatabase(NotesDatabase.NAME)
        database = NotesDatabase.create(context)
        repository = NotesRepository(database, CoroutineScope(Dispatchers.Unconfined)) { now }
    }

    @After
    fun close() {
        database.close()
        context.deleteDatabase(NotesDatabase.NAME)
    }

    private suspend fun bodies(folderId: Long? = null, query: String = "") =
        repository.notes(folderId, query).first().map { it.body }

    @Test
    fun startsWithTheDefaultFolder() = runBlocking {
        assertEquals(listOf(FolderSummary(DEFAULT_FOLDER_ID, "Notes", 0)), repository.folderSummaries().first())
    }

    @Test
    fun pinnedNotesComeFirstThenMostRecentlyEdited() = runBlocking {
        val first = repository.createNote(DEFAULT_FOLDER_ID, "First")
        now = 2_000
        repository.createNote(DEFAULT_FOLDER_ID, "Second")
        now = 3_000
        val third = repository.createNote(DEFAULT_FOLDER_ID, "Third")
        repository.setPinned(first, true)
        now = 4_000
        repository.saveBody(third, "Third, edited")

        assertEquals(listOf("First", "Third, edited", "Second"), bodies())
    }

    @Test
    fun notesStartWithNoColorAndKeepTheOneTheyAreGiven() = runBlocking {
        val a = repository.createNote(DEFAULT_FOLDER_ID, "A")
        val b = repository.createNote(DEFAULT_FOLDER_ID, "B")
        assertEquals(NoteColor.DEFAULT, repository.get(a)!!.noteColor)

        repository.setColor(listOf(a), NoteColor.TEAL)

        assertEquals(NoteColor.TEAL, repository.get(a)!!.noteColor)
        assertEquals(NoteColor.DEFAULT, repository.get(b)!!.noteColor)
    }

    @Test
    fun savingTheSameBodyKeepsTheEditTime() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Same")
        now = 9_000
        repository.saveBody(id, "Same")
        assertEquals(1_000L, repository.get(id)?.updatedAt)
    }

    @Test
    fun searchMatchesAnywhereInTheBodyAndTreatsWildcardsLiterally() = runBlocking {
        repository.createNote(DEFAULT_FOLDER_ID, "Trip\nPack the charger")
        repository.createNote(DEFAULT_FOLDER_ID, "Budget\n50% saved")
        repository.createNote(DEFAULT_FOLDER_ID, "Budget\n50 saved")

        assertEquals(listOf("Trip\nPack the charger"), bodies(query = "CHARGER"))
        assertEquals(listOf("Budget\n50% saved"), bodies(query = "50%"))
    }

    @Test
    fun deletingAFolderMovesItsNotesToRecentlyDeleted() = runBlocking {
        val work = repository.createFolder("Work")
        val note = repository.createNote(work, "Standup")
        repository.createNote(DEFAULT_FOLDER_ID, "Home")

        repository.deleteFolder(work)

        assertEquals(listOf("Notes"), repository.folderSummaries().first().map { it.name })
        assertEquals(listOf("Home"), bodies())
        assertEquals(listOf("Standup"), repository.deleted().first().map { it.body })

        repository.restore(listOf(note))
        assertEquals(DEFAULT_FOLDER_ID, repository.get(note)?.folderId)
    }

    @Test
    fun theDefaultFolderCannotBeDeleted() = runBlocking {
        repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        repository.deleteFolder(DEFAULT_FOLDER_ID)
        assertEquals(listOf("Keep"), bodies())
    }

    @Test
    fun deleteForeverOnlyRemovesNotesAlreadyDeleted() = runBlocking {
        val live = repository.createNote(DEFAULT_FOLDER_ID, "Live")
        val gone = repository.createNote(DEFAULT_FOLDER_ID, "Gone")
        repository.delete(listOf(gone))

        repository.deleteForever(listOf(live, gone))

        assertEquals(listOf("Live"), bodies())
        assertEquals(0, repository.deletedCount().first())
    }

    @Test
    fun purgeRemovesOnlyNotesPastTheirThirtyDays() = runBlocking {
        val old = repository.createNote(DEFAULT_FOLDER_ID, "Old")
        val recent = repository.createNote(DEFAULT_FOLDER_ID, "Recent")
        val day = TimeUnit.DAYS.toMillis(1)
        now = 100 * day
        repository.delete(listOf(old))
        now = 102 * day
        repository.delete(listOf(recent))

        now = 131 * day
        repository.purgeExpired()

        assertEquals(listOf("Recent"), repository.deleted().first().map { it.body })
    }

    @Test
    fun aDraftIsOnlyInsertedOnceItHasText() = runBlocking {
        val draft = repository.draft("a", null, DEFAULT_FOLDER_ID)
        draft.save("  ")
        assertNull(draft.id.value)
        assertEquals(emptyList<String>(), bodies())

        draft.save("Idea")
        draft.save("Idea, more")
        assertEquals(listOf("Idea, more"), bodies())
    }

    @Test
    fun closingAnEmptiedDraftDiscardsItWithoutRecentlyDeleted() = runBlocking {
        val draft = repository.draft("b", null, DEFAULT_FOLDER_ID)
        draft.save("Temporary")
        draft.close("")

        assertNull(draft.id.value)
        assertEquals(emptyList<String>(), bodies())
        assertEquals(0, repository.deletedCount().first())
    }

    @Test
    fun theSameKeyReturnsTheSameDraft() {
        val draft = repository.draft("c", null, DEFAULT_FOLDER_ID)
        assertEquals(draft, repository.draft("c", 42, DEFAULT_FOLDER_ID))
        repository.releaseDraft("c")
        assertEquals(42L, repository.draft("c", 42, DEFAULT_FOLDER_ID).id.value)
    }

    @Test
    fun colorCountsSkipDefaultAndDeletedNotes() = runBlocking {
        val a = repository.createNote(DEFAULT_FOLDER_ID, "A")
        val b = repository.createNote(DEFAULT_FOLDER_ID, "B")
        val c = repository.createNote(DEFAULT_FOLDER_ID, "C")
        repository.createNote(DEFAULT_FOLDER_ID, "D")
        repository.setColor(listOf(a, b), NoteColor.PINK)
        repository.setColor(listOf(c), NoteColor.RED)
        assertEquals(listOf(NoteColor.RED to 1, NoteColor.PINK to 2), repository.colorCounts().first())

        repository.delete(listOf(c))
        assertEquals(listOf(NoteColor.PINK to 2), repository.colorCounts().first())
    }
}
