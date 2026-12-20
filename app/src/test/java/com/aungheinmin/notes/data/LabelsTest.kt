package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class LabelsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: NotesDatabase
    private lateinit var repository: NotesRepository

    @Before
    fun open() {
        context.deleteDatabase(NotesDatabase.NAME)
        database = NotesDatabase.create(context)
        repository = NotesRepository(database, CoroutineScope(Dispatchers.Unconfined)) { 1_000L }
    }

    @After
    fun close() {
        database.close()
        context.deleteDatabase(NotesDatabase.NAME)
    }

    private suspend fun labelled(labelId: Long) = repository.notes(null, "", labelId).first().map { it.body }

    @Test
    fun labelNamesAreUniqueIgnoringCase() = runBlocking {
        val work = repository.createLabel("Work")!!
        assertNull(repository.createLabel(" work "))
        repository.createLabel("Ideas")
        repository.renameLabel(work, "IDEAS")
        assertEquals(listOf("Ideas", "Work"), repository.labelSummaries().first().map { it.name })
    }

    @Test
    fun aLabelListsOnlyItsLiveNotes() = runBlocking {
        val work = repository.createLabel("Work")!!
        val plan = repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        val trip = repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        repository.createNote(DEFAULT_FOLDER_ID, "Other")
        repository.setLabel(plan, work, true)
        repository.setLabel(trip, work, true)
        repository.delete(listOf(trip))

        assertEquals(listOf("Plan"), labelled(work))
        assertEquals(1, repository.labelSummaries().first().single().noteCount)
    }

    @Test
    fun deletingALabelKeepsItsNotes() = runBlocking {
        val work = repository.createLabel("Work")!!
        val ids = (1..100).map { repository.createNote(DEFAULT_FOLDER_ID, "Note $it") }
        ids.forEach { repository.setLabel(it, work, true) }

        repository.deleteLabel(work)

        assertEquals(100, repository.notes(null, "").first().size)
        assertTrue(repository.noteLabels().first().isEmpty())
        assertTrue(repository.labelSummaries().first().isEmpty())
    }

    @Test
    fun aNewNoteFromALabelStartsWithIt() = runBlocking {
        val ideas = repository.createLabel("Ideas")!!
        val draft = repository.draft("key", null, DEFAULT_FOLDER_ID, ideas)
        draft.save("Idea", null)

        assertEquals(listOf("Idea"), labelled(ideas))
    }

    @Test
    fun aLabelDeletedBeforeTheNoteIsSavedIsSkipped() = runBlocking {
        val gone = repository.createLabel("Gone")!!
        val draft = repository.draft("key", null, DEFAULT_FOLDER_ID)
        draft.setLabel(gone, true)
        repository.deleteLabel(gone)
        draft.save("Still saves", null)

        assertEquals(listOf("Still saves"), repository.notes(null, "").first().map { it.body })
    }
}
