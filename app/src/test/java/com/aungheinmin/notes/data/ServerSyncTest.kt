package com.aungheinmin.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

class FakeSettings : SyncedSettings {
    val values = mutableMapOf<String, Any>(Settings.SYNC_THEME to "SYSTEM", Settings.SYNC_GROUP_BY_DATE to true)
    private val at = MutableStateFlow(0L)
    override val syncedChangedAt: Long get() = at.value
    override val syncedChangedAtFlow: Flow<Long> = at

    fun change(key: String, value: Any, now: Long) {
        values[key] = value
        at.value = now
    }

    override fun syncedValues(): Map<String, Any> = values.toMap()

    override fun applySynced(values: Map<String, Any>, changedAt: Long) {
        this.values.putAll(values)
        at.value = changedAt
    }
}

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class ServerSyncTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = FakeSyncServer()
    private val phones = mutableListOf<Phone>()

    private inner class Phone(name: String, private val maxBatchBytes: Int = ServerSync.MAX_BATCH_BYTES) {
        val phone = TestPhone(context, "sync-$name.db".also { context.deleteDatabase(it) })
        val settings = FakeSettings()
        var server = this@ServerSyncTest.server
        var user = "u1"
        val sync get() = ServerSync(phone.database, server, settings, clock = { phone.now }, maxBatchBytes = maxBatchBytes)
        val repository get() = phone.repository

        suspend fun sync() = sync.sync("token", user)
        suspend fun bodies(): Set<String> = phone.notes().map { it.body }.toSet()
        suspend fun info(): SyncInfo = sync.info().first()
    }

    private fun phone(name: String, maxBatchBytes: Int = ServerSync.MAX_BATCH_BYTES) = Phone(name, maxBatchBytes).also { phones += it }

    @After
    fun close() {
        phones.forEach {
            it.phone.database.close()
            context.deleteDatabase(it.phone.name)
        }
    }

    @Test
    fun notesFoldersAndLabelsReachAnotherPhone() = runBlocking {
        val a = phone("a")
        val work = a.repository.createFolder("Work")
        val note = a.repository.createNote(work, "Plan\nDetails")
        val home = a.repository.createLabel("Home")!!
        a.repository.setLabel(note, home, true)
        a.repository.setPinned(note, true)
        a.sync()

        val b = phone("b")
        b.phone.now = 2_000
        b.sync()

        val got = b.phone.notes().single()
        assertEquals("Plan\nDetails", got.body)
        assertTrue(got.pinned)
        assertEquals("Work", b.phone.folders().single { it.id == got.folderId }.name)
        assertEquals(listOf("Home"), b.phone.labelsOf(got.id))
        assertEquals(1, b.phone.folders().count { it.name == "Work" })
    }

    @Test
    fun aNoteGoesUpWithTheAgreedShape() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Rich", doc = "{\"v\":1}")
        val label = a.repository.createLabel("Tag")!!
        a.repository.setLabel(id, label, true)
        a.sync()

        val note = JSONObject(server.bodies.last()).getJSONArray("notes").getJSONObject(0)
        assertEquals(DEFAULT_FOLDER_UID, note.getString("folderUid"))
        assertEquals("{\"v\":1}", note.getString("doc"))
        assertTrue(note.isNull("deletedAt"))
        assertEquals(1, note.getJSONArray("labelUids").length())
        assertEquals(0, note.getInt("color"))
        assertEquals(1_000L, note.getLong("changedAt"))
    }

    @Test
    fun lockedNotesAreNeverSent() = runBlocking {
        val a = phone("a")
        val secret = a.repository.createNote(DEFAULT_FOLDER_ID, "Secret plans")
        a.repository.lock(listOf(secret))
        a.repository.createNote(DEFAULT_FOLDER_ID, "Shopping")
        a.sync()

        assertEquals(listOf("Shopping"), server.notes.map { it.body })
        assertTrue(server.bodies.none { "Secret" in it })
        assertTrue(server.tombstones.isEmpty())
    }

    @Test
    fun lockingSendsADeletionAndUnlockingSendsTheNoteAgain() = runBlocking {
        val a = phone("a")
        val diary = a.repository.createNote(DEFAULT_FOLDER_ID, "Diary")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        assertEquals(setOf("Diary"), b.bodies())

        a.phone.now = 3_000
        a.repository.lock(listOf(diary))
        a.sync()
        assertTrue(server.notes.isEmpty())
        assertEquals(listOf(SyncKind.NOTE), server.tombstones.map { it.kind })
        assertFalse("Diary" in server.bodies.last())
        // The deletion comes back to the phone that sent it, which keeps its locked note.
        assertTrue(a.phone.database.backupDao().lockedNotes().isNotEmpty())

        b.phone.now = 3_500
        b.sync()
        assertEquals(emptySet<String>(), b.bodies())

        a.phone.now = 4_000
        a.repository.unlock(listOf(diary))
        a.sync()
        assertEquals(listOf("Diary"), server.notes.map { it.body })
        b.phone.now = 4_500
        b.sync()
        assertEquals(setOf("Diary"), b.bodies())
    }

    @Test
    fun whatIsDeletedForGoodGoesEverywhere() = runBlocking {
        val a = phone("a")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        val trip = a.repository.createFolder("Trip")
        val tag = a.repository.createLabel("Tag")!!
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()

        a.phone.now = 3_000
        a.repository.delete(listOf(old))
        a.repository.deleteForever(listOf(old))
        a.repository.deleteFolder(trip)
        a.repository.deleteLabel(tag)
        a.sync()
        assertEquals(setOf(SyncKind.NOTE, SyncKind.FOLDER, SyncKind.LABEL), server.tombstones.map { it.kind }.toSet())

        b.phone.now = 4_000
        b.sync()
        assertEquals(setOf("Keep"), b.bodies())
        assertTrue(b.phone.folders().none { it.name == "Trip" })
        assertTrue(b.repository.labelSummaries().first().isEmpty())

        a.phone.now = 5_000
        a.sync()
        assertEquals(setOf("Keep"), a.bodies())
        assertFalse(a.info().hasChanges)
    }

    @Test
    fun aDeletedNoteComesBackWhenAnotherPhoneChangedItSince() = runBlocking {
        val a = phone("a")
        val note = a.repository.createNote(DEFAULT_FOLDER_ID, "Draft")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        b.phone.now = 3_000
        b.repository.saveContent(b.phone.notes().single().id, "Draft, finished", null)
        b.sync()

        a.phone.now = 4_000
        a.repository.delete(listOf(note))
        a.repository.deleteForever(listOf(note))
        a.sync()

        assertEquals(setOf("Draft, finished"), a.bodies())
        assertEquals(listOf("Draft, finished"), server.notes.map { it.body })
    }

    @Test
    fun whenBothPhonesEditedANoteBothTextsAreKept() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Note")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()

        a.phone.now = 5_000
        a.repository.saveContent(id, "Note from A", null)
        a.sync()
        b.phone.now = 6_000
        b.repository.saveContent(b.phone.notes().single().id, "Note from B", null)
        b.sync()
        a.phone.now = 7_000
        a.sync()

        assertEquals(setOf("Note from A", "Note from B"), b.bodies())
        assertEquals(setOf("Note from A", "Note from B"), a.bodies())
    }

    /** Two phones that both have the one note "Note", last synced at 2000. */
    private suspend fun phonesWithOneNote(): Pair<Phone, Phone> {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Note")
        a.sync()
        val b = phone("b")
        a.phone.now = 2_000
        b.phone.now = 2_000
        b.sync()
        a.sync()
        return a to b
    }

    private suspend fun Phone.only(): Note = phone.notes().single()

    @Test
    fun pinningHereAfterAnEditThereIsOneNoteWithBoth() = runBlocking {
        val (a, b) = phonesWithOneNote()
        b.phone.now = 5_000
        b.repository.saveContent(b.only().id, "Note from B", null)
        b.sync()
        a.phone.now = 6_000
        a.repository.setPinned(a.only().id, true)
        a.sync()
        b.phone.now = 7_000
        b.sync()

        for (p in listOf(a, b)) {
            assertEquals(listOf("Note from B" to true), p.phone.notes().map { it.body to it.pinned })
            assertFalse(p.info().hasChanges)
        }
    }

    @Test
    fun pinningHereBeforeAnEditThereAddsNoCopy() = runBlocking {
        val (a, b) = phonesWithOneNote()
        a.phone.now = 4_000
        a.repository.setPinned(a.only().id, true)
        b.phone.now = 5_000
        b.repository.saveContent(b.only().id, "Note from B", null)
        b.sync()
        a.phone.now = 6_000
        a.sync()

        assertEquals(listOf("Note from B"), a.phone.notes().map { it.body })
    }

    @Test
    fun anUploadWhoseAnswerWasLostIsNotAConflictWithLaterEdits() = runBlocking {
        val (a, _) = phonesWithOneNote()
        a.phone.now = 5_000
        a.repository.setPinned(a.only().id, true)
        a.repository.saveContent(a.only().id, "First edit", null)
        server.afterStoring = { if (it.notes.isNotEmpty()) throw IOException("connection lost") }
        try {
            a.sync()
            fail("The sync should have failed")
        } catch (e: IOException) {
            server.afterStoring = {}
        }
        a.phone.now = 6_000
        a.repository.saveContent(a.only().id, "Second edit", null)
        a.sync()

        assertEquals(listOf("Second edit"), a.phone.notes().map { it.body })
        assertEquals(listOf("Second edit"), server.notes.map { it.body })
    }

    @Test
    fun typingWhileASyncRunsKeepsOneNote() = runBlocking {
        val (a, _) = phonesWithOneNote()
        a.phone.now = 5_000
        a.repository.saveContent(a.only().id, "First edit", null)
        server.afterStoring = {
            if (it.notes.isNotEmpty()) {
                server.afterStoring = {}
                a.phone.now = 5_500
                a.repository.saveContent(a.only().id, "Second edit", null)
            }
        }
        a.sync()

        assertEquals(listOf("Second edit"), a.phone.notes().map { it.body })
        assertTrue(a.info().hasChanges)
        a.sync()
        assertEquals(listOf("Second edit"), server.notes.map { it.body })
    }

    @Test
    fun aPhoneWhoseClockIsAheadDoesNotMakeCopiesOnTheOther() = runBlocking {
        val (a, b) = phonesWithOneNote()
        b.phone.now = 9_000
        b.repository.saveContent(b.only().id, "First edit", null)
        b.sync()
        a.phone.now = 3_000
        a.sync()
        b.phone.now = 9_500
        b.repository.saveContent(b.only().id, "Second edit", null)
        b.sync()
        a.phone.now = 3_500
        a.sync()

        assertEquals(listOf("Second edit"), a.phone.notes().map { it.body })
    }

    @Test
    fun anEditThatReachesTheServerJustBeforeThisPhonesIsStillKept() = runBlocking {
        val (a, b) = phonesWithOneNote()
        a.phone.now = 5_000
        a.repository.saveContent(a.only().id, "Note from A", null)
        b.phone.now = 6_000
        b.repository.saveContent(b.only().id, "Note from B", null)
        server.beforeStoring = {
            if (it.notes.isNotEmpty()) {
                server.beforeStoring = {}
                b.sync()
            }
        }
        a.sync()
        // The kept copy goes up with A's next sync, and B gets it on the one after.
        a.sync()
        b.sync()

        assertEquals(setOf("Note from A", "Note from B"), a.bodies())
        assertEquals(setOf("Note from A", "Note from B"), b.bodies())
    }

    @Test
    fun theLatestChangeWins() = runBlocking {
        val a = phone("a")
        val work = a.repository.createFolder("Work")
        val id = a.repository.createNote(work, "Note")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()

        b.phone.now = 3_000
        b.repository.renameFolder(b.phone.folders().single { it.name == "Work" }.id, "Office")
        b.repository.setColor(listOf(b.phone.notes().single().id), NoteColor.entries[2])
        b.sync()
        a.phone.now = 4_000
        a.sync()

        assertTrue(a.phone.folders().any { it.name == "Office" })
        assertTrue(a.phone.folders().none { it.name == "Work" })
        assertEquals(2, a.repository.get(id)!!.color)
    }

    @Test
    fun foldersWithTheSameNameBecomeOne() = runBlocking {
        val a = phone("a")
        a.repository.createFolder("Work")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        val local = b.repository.createFolder("Work")
        b.repository.createNote(local, "In B's Work")
        b.sync()

        assertEquals(1, b.phone.folders().count { it.name == "Work" })
        assertEquals(1, server.folders.count { it.name == "Work" })
        assertEquals(server.folders.single { it.name == "Work" }.uid, server.notes.single().folderUid)
    }

    @Test
    fun pullingFollowsMoreAndStoresTheCursor() = runBlocking {
        server.pageSize = 2
        val a = phone("a")
        repeat(5) { a.repository.createNote(DEFAULT_FOLDER_ID, "Note $it") }
        a.sync()

        val b = phone("b")
        b.phone.now = 2_000
        val before = server.requests.size
        b.sync()
        val pulls = server.requests.drop(before)
        assertEquals((0 until 5).map { "Note $it" }.toSet(), b.bodies())
        assertTrue(pulls.size >= 3)
        assertEquals(0L, pulls.first().since)
        assertEquals(pulls.map { it.since }.sorted(), pulls.map { it.since })
        assertEquals(server.lastSeq, b.phone.database.syncDao().meta()!!.cursor)

        val again = server.requests.size
        b.phone.now = 3_000
        b.sync()
        assertEquals(server.lastSeq, server.requests[again].since)
        assertEquals(1, server.requests.size - again)
    }

    @Test
    fun aFailedSyncLeavesTheCursorForNextTime() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "One")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        server.failures += java.io.IOException("offline")
        runCatching { b.sync() }
        assertEquals(SyncMeta(userId = "u1"), b.phone.database.syncDao().meta())
        b.sync()
        assertEquals(setOf("One"), b.bodies())
    }

    @Test
    fun pushesGoInBatchesUnderTheLimit() = runBlocking {
        val a = phone("a", maxBatchBytes = 2_000)
        repeat(10) { a.repository.createNote(DEFAULT_FOLDER_ID, "Note $it " + "x".repeat(300)) }
        a.sync()

        val pushes = server.requests.filter { it.itemCount > 0 }
        assertTrue(pushes.size >= 3)
        assertTrue(server.bodies.all { it.toByteArray().size <= 2_000 })
        assertEquals(10, server.notes.size)
        assertFalse(a.info().hasChanges)
    }

    @Test
    fun batchesKeepUnderTheSizeAndItemLimitsAndLeaveOutWhatCanNeverFit() {
        val settings = SyncSettings(mapOf("theme" to "DARK"), 5)
        val notes = (0 until 10).map { note("n$it", "x".repeat(300)) }
        val split = ServerSync.batches(SyncRequest(0, notes = notes, settings = settings), maxBytes = 1_500)
        assertTrue(split.size > 1)
        assertTrue(split.all { it.toJson().toByteArray().size <= 1_500 })
        assertEquals(notes, split.flatMap { it.notes })
        assertEquals(settings, split.first().settings)
        assertTrue(split.drop(1).all { it.settings == null })

        val many = (0 until 2_500).map { SyncDeleted(SyncKind.NOTE, "d$it", 1) }
        assertEquals(listOf(1000, 1000, 500), ServerSync.batches(SyncRequest(0, deleted = many)).map { it.itemCount })

        val huge = note("huge", "x".repeat(4_000_000))
        val small = note("small", "hi")
        assertEquals(listOf(small), ServerSync.batches(SyncRequest(0, notes = listOf(huge, small))).flatMap { it.notes })
        assertTrue(ServerSync.batches(SyncRequest(0)).isEmpty())
    }

    @Test
    fun nulCharactersAreLeftOut() = runBlocking {
        val a = phone("a")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Bad\u0000text")
        a.sync()
        assertEquals("Badtext", server.notes.single().body)
    }

    @Test
    fun settingsFollowTheAccount() = runBlocking {
        val a = phone("a")
        a.settings.change(Settings.SYNC_THEME, "DARK", 3_000)
        a.sync()
        assertEquals("DARK", server.storedSettings!!.values[Settings.SYNC_THEME])

        val b = phone("b")
        b.settings.change(Settings.SYNC_GROUP_BY_DATE, false, 1_000)
        b.phone.now = 4_000
        val before = server.requests.size
        b.sync()
        assertEquals("DARK", b.settings.values[Settings.SYNC_THEME])
        assertEquals(3_000L, b.settings.syncedChangedAt)
        assertTrue(server.requests.drop(before).all { it.settings == null })
        assertFalse(b.info().hasChanges)

        b.phone.now = 5_000
        b.settings.change(Settings.SYNC_THEME, "LIGHT", 5_000)
        assertTrue(b.info().hasChanges)
        b.sync()
        a.phone.now = 6_000
        a.sync()
        assertEquals("LIGHT", a.settings.values[Settings.SYNC_THEME])
    }

    @Test
    fun aDeletedLabelComesOffNotes() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Tagged")
        val tag = a.repository.createLabel("Tag")!!
        a.repository.setLabel(id, tag, true)
        a.sync()

        server.delete(SyncDeleted(SyncKind.LABEL, server.labels.single().uid, 2_000))
        a.phone.now = 3_000
        a.sync()

        assertTrue(a.repository.labelSummaries().first().isEmpty())
        assertEquals(emptyList<String>(), a.phone.labelsOf(id))
        assertEquals(setOf("Tagged"), a.bodies())
    }

    @Test
    fun aNoteChangedHereAfterItWasDeletedElsewhereIsKept() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Note")
        a.sync()
        a.phone.now = 5_000
        a.repository.saveContent(id, "Note, edited", null)
        server.delete(SyncDeleted(SyncKind.NOTE, server.notes.single().uid, 2_000))
        a.sync()

        assertEquals(setOf("Note, edited"), a.bodies())
        assertEquals(listOf("Note, edited"), server.notes.map { it.body })
    }

    @Test
    fun aTrashedNoteThisPhoneNeverHadIsLeftAlone() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Gone")
        a.repository.delete(listOf(id))
        a.sync()

        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        b.phone.now = 3_000
        b.sync()

        assertTrue(b.phone.deleted().isEmpty())
        assertEquals(listOf("Gone"), server.notes.map { it.body })
        assertTrue(server.tombstones.isEmpty())
    }

    @Test
    fun infoSaysWhenChangesAreWaiting() = runBlocking {
        val a = phone("a")
        assertNull(a.info().lastSyncAt)
        a.repository.createNote(DEFAULT_FOLDER_ID, "New")
        assertTrue(a.info().hasChanges)
        a.sync()
        assertEquals(SyncInfo(1_000, false), a.info())

        a.phone.now = 2_000
        a.repository.createFolder("Later")
        assertTrue(a.info().hasChanges)
        a.sync.claim("someone else")
        assertNull(a.info().lastSyncAt)
    }

    @Test
    fun theWireFormatReadsBack() {
        val response = SyncResponse(
            cursor = 9,
            more = true,
            folders = listOf(SyncFolder("f", "Work", 1)),
            labels = listOf(SyncLabel("l", "Home", 2)),
            notes = listOf(note("n", "Body").copy(doc = "{}", deletedAt = 7, labelUids = listOf("l"))),
            deleted = listOf(SyncDeleted(SyncKind.FOLDER, "x", 3)),
            settings = SyncSettings(mapOf("theme" to "DARK", "ruledLines" to true), 4),
        )
        assertEquals(response, SyncResponse.parse(response.toJson()))
        val sparse = SyncResponse.parse("""{"cursor":3,"more":false,"settings":null}""")
        assertEquals(SyncResponse(3, false), sparse)
    }

    @Test
    fun whatWasDeletedWhileSignedOutGoesUpOnSigningBackIntoTheSameAccount() = runBlocking {
        val a = phone("a")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()

        // Signed out: nothing syncs, and the sync state stays, still tagged with u1.
        a.phone.now = 3_000
        a.repository.delete(listOf(old))
        a.repository.deleteForever(listOf(old))

        a.phone.now = 4_000
        a.sync.claim("u1")
        a.sync()
        assertEquals(listOf("Keep"), server.notes.map { it.body })
        assertEquals(listOf(SyncKind.NOTE), server.tombstones.map { it.kind })

        b.phone.now = 5_000
        b.sync()
        assertEquals(setOf("Keep"), b.bodies())
        a.phone.now = 6_000
        a.sync()
        assertEquals(setOf("Keep"), a.bodies())
    }

    @Test
    fun anotherAccountStartsFresh() = runBlocking {
        val a = phone("a")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        a.repository.createNote(DEFAULT_FOLDER_ID, "Keep")
        a.sync()
        a.phone.now = 2_000
        a.repository.delete(listOf(old))
        a.repository.deleteForever(listOf(old))

        val second = FakeSyncServer()
        a.server = second
        a.user = "u2"
        a.sync()

        assertEquals(0L, second.requests.first().since)
        assertTrue(second.tombstones.isEmpty())
        assertTrue(second.bodies.none { "Old" in it })
        assertEquals(listOf("Keep"), second.notes.map { it.body })
        val meta = a.phone.database.syncDao().meta()!!
        assertEquals("u2", meta.userId)
        assertEquals(second.lastSeq, meta.cursor)
    }

    @Test
    fun syncStateWithNoAccountOnItStartsFresh() = runBlocking {
        val a = phone("a")
        val dao = a.phone.database.syncDao()
        // As a database could hold it with no account recorded: a row for a note no longer here, and a cursor.
        dao.putSynced(listOf(SyncedItem(SyncKind.NOTE, "gone", 500)))
        dao.putMeta(SyncMeta(cursor = 42, lastSyncAt = 900))
        a.repository.createNote(DEFAULT_FOLDER_ID, "Here")
        a.sync()

        assertEquals(0L, server.requests.first().since)
        assertTrue(server.tombstones.isEmpty())
        assertEquals(listOf("Here"), server.notes.map { it.body })
        assertEquals("u1", dao.meta()!!.userId)
        assertTrue(dao.synced().none { it.uid == "gone" })
    }

    @Test
    fun priorityNotesAreSavedEvenWhenTheOthersDoNotFit() = runBlocking {
        val a = phone("a")
        val old = a.repository.createNote(DEFAULT_FOLDER_ID, "Old")
        a.sync()

        a.phone.now = 2_000
        a.repository.createNote(DEFAULT_FOLDER_ID, "Plain")
        a.repository.setPriority(a.repository.createNote(DEFAULT_FOLDER_ID, "Wanted"), true)
        a.repository.delete(listOf(old))
        a.repository.deleteForever(listOf(old))
        server.refuses = { request -> request.notes.any { it.priority != true } }
        assertTrue(runCatching { a.sync() }.exceptionOrNull() is AuthApiException)
        assertEquals(listOf("Wanted"), server.notes.map { it.body })
        assertEquals(1, server.tombstones.size)
        assertTrue(a.info().hasChanges)

        server.refuses = { false }
        val before = server.requests.size
        a.sync()
        assertEquals(setOf("Wanted", "Plain"), server.notes.map { it.body }.toSet())
        assertEquals(listOf("Plain"), server.requests.drop(before).flatMap { it.notes }.map { it.body })
        assertFalse(a.info().hasChanges)
    }

    @Test
    fun thePriorityListIsTheSameOnEveryPhone() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Wanted")
        a.repository.setPriority(id, true)
        a.sync()
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        assertEquals(1, b.repository.priorityCount().first())

        b.phone.now = 3_000
        b.repository.setPriority(b.phone.notes().single().id, false)
        b.sync()
        a.phone.now = 4_000
        a.sync()
        assertEquals(0, a.repository.priorityCount().first())
        assertEquals(setOf("Wanted"), a.bodies())
    }

    @Test
    fun aMarkMissedByAnOlderAppVersionIsPickedUpFromTheStart() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Wanted")
        a.repository.setPriority(id, true)
        a.sync()

        // What the upgrade leaves: the same version of the note without its mark, and the cursor back at 0.
        val dao = a.phone.database.syncDao()
        dao.takePriority(id, false)
        dao.putMeta(dao.meta()!!.copy(cursor = 0))
        a.phone.now = 2_000
        a.sync()

        assertTrue(a.repository.get(id)!!.priority)
        assertEquals(1, a.phone.notes().size)
    }

    @Test
    fun aBudgetReachesTheOtherPhoneAndSoDoesTakingItOff() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        a.repository.setBudget(id, 30_000_000)
        a.sync()
        assertEquals(30_000_000L, JSONObject(server.bodies.last()).getJSONArray("notes").getJSONObject(0).getLong("budget"))
        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        assertEquals(30_000_000L, b.phone.notes().single().budget)

        b.phone.now = 3_000
        b.repository.setBudget(b.phone.notes().single().id, 0)
        b.sync()
        assertEquals(0L, JSONObject(server.bodies.last()).getJSONArray("notes").getJSONObject(0).getLong("budget"))
        a.phone.now = 4_000
        a.sync()
        assertEquals(0L, a.repository.get(id)!!.budget)
    }

    @Test
    fun aServerThatDoesNotKnowBudgetsNeverTakesOneAway() = runBlocking {
        server.knowsBudgets = false
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        a.repository.setBudget(id, 500)
        a.sync()
        assertEquals(500L, a.repository.get(id)!!.budget)

        val b = phone("b")
        b.phone.now = 2_000
        b.sync()
        b.phone.now = 3_000
        b.repository.saveContent(b.phone.notes().single().id, "Trip\nHotel", null)
        b.sync()
        a.phone.now = 4_000
        a.sync()
        assertEquals("Trip\nHotel" to 500L, a.repository.get(id)!!.let { it.body to it.budget })
    }

    @Test
    fun aBudgetMissedByAnOlderAppVersionIsPickedUpButANewServersZeroIsNot() = runBlocking {
        val a = phone("a")
        val id = a.repository.createNote(DEFAULT_FOLDER_ID, "Trip")
        a.repository.setBudget(id, 500)
        a.sync()

        val dao = a.phone.database.syncDao()
        dao.takeBudget(id, 0)
        dao.putMeta(dao.meta()!!.copy(cursor = 0))
        a.phone.now = 2_000
        a.sync()
        assertEquals(500L, a.repository.get(id)!!.budget)

        // The same version of the note, from a server that learned about budgets only after it was sent.
        val zero = server.notes.single().copy(budget = 0)
        a.sync.applyItems(SyncResponse(cursor = 1, more = false, notes = listOf(zero)), lastSyncAt = 0)
        assertEquals(500L, a.repository.get(id)!!.budget)
    }

    private fun note(uid: String, body: String) = SyncNote(
        uid = uid,
        folderUid = DEFAULT_FOLDER_UID,
        body = body,
        doc = null,
        pinned = false,
        color = 0,
        createdAt = 1,
        updatedAt = 1,
        changedAt = 1,
        deletedAt = null,
        labelUids = emptyList(),
    )
}
