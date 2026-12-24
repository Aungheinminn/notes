package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** My Drive, as far as the app's own files go. */
class FakeDriveTree : DriveTree {
    class Item(var name: String, var parent: String?, val folder: Boolean, var bytes: ByteArray = ByteArray(0), var trashed: Boolean = false)

    val items = linkedMapOf<String, Item>()
    var writes = 0
    private var next = 1

    override suspend fun isLive(id: String) = items[id]?.trashed == false

    override suspend fun createFolder(name: String, parent: String?): String = add(Item(name, parent, folder = true))

    override suspend fun createFile(name: String, parent: String, bytes: ByteArray, mimeType: String): String =
        add(Item(name, parent, folder = false, bytes = bytes))

    override suspend fun updateFile(id: String, bytes: ByteArray, mimeType: String) {
        writes++
        (items[id] ?: throw DriveException(404)).bytes = bytes
    }

    override suspend fun updateMetadata(id: String, name: String?, fromParent: String?, toParent: String?) {
        writes++
        val item = items[id] ?: throw DriveException(404)
        if (name != null) item.name = name
        if (fromParent != null && toParent != null) item.parent = toParent
        item.trashed = false
    }

    override suspend fun trash(id: String) {
        writes++
        items[id]?.trashed = true
    }

    override suspend fun delete(id: String) {
        writes++
        items.remove(id)
    }

    private fun add(item: Item): String {
        writes++
        return "d${next++}".also { items[it] = item }
    }

    /** Every file you'd see in Drive, by path, with its text. Anything inside a trashed folder is hidden too. */
    fun visible(): Map<String, String> = items.filterValues { !it.folder }.mapNotNull { (_, item) ->
        var path = item.name
        var parent = item.parent
        if (item.trashed) return@mapNotNull null
        while (parent != null) {
            val folder = items.getValue(parent)
            if (folder.trashed) return@mapNotNull null
            path = folder.name + "/" + path
            parent = folder.parent
        }
        path to String(item.bytes)
    }.toMap()
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class DriveMirrorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val drive = FakeDrive()
    private val tree = FakeDriveTree()
    private val mirror = DriveMirror()
    private val phones = mutableListOf<TestPhone>()

    private val README = "Notes/" + DriveMirror.README_NAME

    private fun phone(name: String) = TestPhone(context, name.also { context.deleteDatabase(it) }).also { phones += it }

    private suspend fun sync(phone: TestPhone) = mirror.sync(phone.backups.snapshot(null), drive, tree)

    @After
    fun close() {
        phones.forEach {
            it.database.close()
            context.deleteDatabase(it.name)
        }
    }

    @Test
    fun foldersAndNotesBecomeTextFiles() = runBlocking {
        val a = phone("a.db")
        val work = a.repository.createFolder("Work")
        a.repository.createFolder("Empty")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Groceries\nmilk")
        a.repository.createNote(work, "Plan/draft\nsteps")
        a.repository.lock(listOf(a.repository.createNote(work, "Secret")))
        a.repository.delete(listOf(a.repository.createNote(work, "Old")))

        sync(a)

        assertEquals(
            mapOf(
                "Notes/Notes/Groceries.txt" to "Groceries\nmilk",
                "Notes/Work/Plan-draft.txt" to "Plan/draft\nsteps",
                README to DriveMirror.README_TEXT,
            ),
            tree.visible(),
        )
        assertEquals(setOf("Notes", "Work", "Empty"), tree.items.values.filter { it.folder && it.parent != null }.map { it.name }.toSet())
    }

    @Test
    fun sameTitlesInAFolderGetNumbered() = runBlocking {
        val a = phone("a.db")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Plan\none")
        a.now = 2_000
        a.repository.createNote(DEFAULT_FOLDER_ID, "plan\ntwo")
        a.repository.createNote(DEFAULT_FOLDER_ID, "   ")

        sync(a)

        assertEquals(
            mapOf("Notes/Notes/Plan.txt" to "Plan\none", "Notes/Notes/plan (2).txt" to "plan\ntwo", "Notes/Notes/Untitled.txt" to "   "),
            tree.visible(),
        )
    }

    @Test
    fun changesInTheAppAreFollowedWithoutCopies() = runBlocking {
        val a = phone("a.db")
        val work = a.repository.createFolder("Work")
        val plan = a.repository.createNote(work, "Plan")
        val trip = a.repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        sync(a)
        val before = tree.items.size

        a.repository.saveContent(plan, "Plan v2\nmore", null)
        a.repository.move(listOf(trip), work)
        a.repository.renameFolder(work, "Office")
        a.repository.delete(listOf(old))
        sync(a)

        assertEquals(mapOf("Notes/Office/Plan v2.txt" to "Plan v2\nmore", "Notes/Office/Trip.txt" to "Trip"), tree.visible())
        assertEquals(before, tree.items.size)
        tree.writes = 0
        sync(a)
        assertEquals(0, tree.writes)
    }

    @Test
    fun lockingANoteDeletesItsFileForGoodWhileDeletingTrashesIt() = runBlocking {
        val a = phone("a.db")
        val secret = a.repository.createNote(DEFAULT_FOLDER_ID, "Secret")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        sync(a)

        a.repository.lock(listOf(secret))
        a.repository.delete(listOf(old))
        sync(a)

        assertEquals(setOf(README), tree.visible().keys)
        assertEquals(listOf("Old.txt", DriveMirror.README_NAME), tree.items.values.filter { !it.folder }.map { it.name })
        assertTrue(tree.items.values.single { it.name == "Old.txt" }.trashed)
    }

    @Test
    fun theReadMeIsThereOnlyWhileThereAreLockedNotes() = runBlocking {
        val a = phone("a.db")
        val secret = a.repository.createNote(DEFAULT_FOLDER_ID, "Secret")
        a.repository.lock(listOf(secret))
        sync(a)
        assertEquals(setOf(README), tree.visible().keys)
        tree.writes = 0
        sync(a)
        assertEquals(0, tree.writes)

        tree.items.values.single { it.name == DriveMirror.README_NAME }.trashed = true
        sync(a)
        assertEquals(setOf(README), tree.visible().keys)

        a.repository.unlock(listOf(secret))
        sync(a)

        assertEquals(setOf("Notes/Notes/Secret.txt"), tree.visible().keys)
        assertTrue(tree.items.values.none { it.name == DriveMirror.README_NAME })
    }

    @Test
    fun whatWasDeletedInDriveIsMadeAgain() = runBlocking {
        val a = phone("a.db")
        val plan = a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        sync(a)
        tree.items.values.single { !it.folder && it.name == "Plan.txt" }.let { file -> tree.items.values.remove(file) }
        a.repository.saveContent(plan, "Plan v2", null)
        sync(a)
        assertEquals(mapOf("Notes/Notes/Plan v2.txt" to "Plan v2"), tree.visible())

        tree.items.values.single { it.folder && it.parent == null }.trashed = true
        sync(a)

        assertEquals(mapOf("Notes/Notes/Plan v2.txt" to "Plan v2"), tree.visible())
    }

    @Test
    fun aSecondPhoneUpdatesTheSameFiles() = runBlocking {
        val a = phone("a.db")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Plan")
        sync(a)
        val b = phone("b.db")
        b.backups.restore(a.backups.snapshot(null), RestoreMode.MERGE, 0)
        b.now = 2_000
        b.repository.saveContent(b.notes().single().id, "Plan from B", null)

        sync(b)

        assertEquals(mapOf("Notes/Notes/Plan from B.txt" to "Plan from B"), tree.visible())
        assertEquals(1, tree.items.values.count { !it.folder })
    }
}
