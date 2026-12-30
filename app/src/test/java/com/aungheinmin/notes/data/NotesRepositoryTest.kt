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
        repository.saveContent(third, "Third, edited", null)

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
    fun savingTheSameContentKeepsTheEditTime() = runBlocking {
        val id = repository.createNote(DEFAULT_FOLDER_ID, "Same")
        now = 9_000
        repository.saveContent(id, "Same", null)
        assertEquals(1_000L, repository.get(id)?.updatedAt)

        val doc = """{"v":1,"blocks":[{"text":"Same","style":"heading"}]}"""
        repository.saveContent(id, "Same", doc)
        assertEquals(9_000L, repository.get(id)?.updatedAt)
        assertEquals(doc, repository.get(id)?.doc)

        now = 10_000
        repository.saveContent(id, "Same", doc)
        assertEquals(9_000L, repository.get(id)?.updatedAt)

        repository.saveContent(id, "Same", null)
        assertEquals(10_000L, repository.get(id)?.updatedAt)
        assertNull(repository.get(id)?.doc)
    }

    @Test
    fun openingARichNoteAndSavingItUnchangedKeepsTheEditTime() = runBlocking {
        val doc = RichDoc(
            listOf(
                RichLine("Trip"),
                RichLine("Pack", list = ListKind.NUMBER),
                RichLine("Charger", check = true, marks = List(7) { Marks.BOLD }),
            ),
        )
        val id = repository.createNote(DEFAULT_FOLDER_ID, doc.body, doc.docJsonOrNull())
        now = 9_000

        val note = repository.get(id)!!
        val loaded = loadRichDoc(note.body, note.doc)
        repository.saveContent(id, loaded.body, loaded.docJsonOrNull())

        assertEquals(doc, loaded)
        assertEquals("Trip\n1. Pack\n☑ Charger", note.body)
        assertEquals(1_000L, repository.get(id)?.updatedAt)
    }

    @Test
    fun aDraftSavesItsDocWithTheBody() = runBlocking {
        val draft = repository.draft("d", null, DEFAULT_FOLDER_ID)
        draft.save("Idea", """{"v":1,"blocks":[{"text":"Idea","style":"mono"}]}""")
        val note = repository.get(draft.id.value!!)!!
        assertEquals("Idea", note.body)
        assertEquals(LineStyle.MONOSPACED, loadRichDoc(note.body, note.doc).lines[0].style)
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
        draft.save("  ", null)
        assertNull(draft.id.value)
        assertEquals(emptyList<String>(), bodies())

        draft.save("Idea", null)
        draft.save("Idea, more", null)
        assertEquals(listOf("Idea, more"), bodies())
    }

    @Test
    fun pinAndColorChosenBeforeTheFirstSaveApplyWhenTheNoteIsInserted() = runBlocking {
        val draft = repository.draft("p", null, DEFAULT_FOLDER_ID)
        draft.setPinned(true)
        draft.setColor(NoteColor.BLUE)
        assertNull(draft.id.value)
        assertEquals(emptyList<String>(), bodies())

        draft.save("Idea", null)
        val note = repository.get(draft.id.value!!)!!
        assertEquals(true, note.pinned)
        assertEquals(NoteColor.BLUE, note.noteColor)
    }

    @Test
    fun aNoteStartedInThePriorityListStaysInIt() = runBlocking {
        repository.createNote(DEFAULT_FOLDER_ID, "Plain")
        val draft = repository.draft("s", null, DEFAULT_FOLDER_ID, priority = true)
        draft.save("Wanted", null)

        assertEquals(listOf("Wanted"), repository.notes(null, "", priority = true).first().map { it.body })
        assertEquals(1, repository.priorityCount().first())
        repository.setPriority(draft.id.value!!, false)
        assertEquals(0, repository.priorityCount().first())
        assertEquals(2, repository.noteCount().first())
    }

    @Test
    fun aBudgetChosenBeforeTheFirstSaveIsKeptAndTheUidIsTheOnePromised() = runBlocking {
        val draft = repository.draft("bud", null, DEFAULT_FOLDER_ID)
        draft.setBudget(500)
        draft.save("Trip", null)

        val note = repository.get(draft.id.value!!)!!
        assertEquals(500L, note.budget)
        assertEquals(draft.newNoteUid, note.uid)
        draft.setBudget(0)
        assertEquals(0L, repository.get(note.id)!!.budget)
    }

    @Test
    fun closingAnEmptiedDraftDiscardsItWithoutRecentlyDeleted() = runBlocking {
        val draft = repository.draft("b", null, DEFAULT_FOLDER_ID)
        draft.save("Temporary", null)
        draft.close("", null)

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
    fun colorCountsListEveryColorAndSkipDefaultAndDeletedNotes() = runBlocking {
        assertEquals(filterChipColors.map { it to 0 }, repository.colorCounts().first())

        val a = repository.createNote(DEFAULT_FOLDER_ID, "A")
        val b = repository.createNote(DEFAULT_FOLDER_ID, "B")
        val c = repository.createNote(DEFAULT_FOLDER_ID, "C")
        repository.createNote(DEFAULT_FOLDER_ID, "D")
        repository.setColor(listOf(a, b), NoteColor.PINK)
        repository.setColor(listOf(c), NoteColor.RED)
        val used = mapOf(NoteColor.RED to 1, NoteColor.PINK to 2)
        assertEquals(filterChipColors.map { it to (used[it] ?: 0) }, repository.colorCounts().first())

        repository.delete(listOf(c))
        assertEquals(filterChipColors.map { it to if (it == NoteColor.PINK) 2 else 0 }, repository.colorCounts().first())
    }
}
