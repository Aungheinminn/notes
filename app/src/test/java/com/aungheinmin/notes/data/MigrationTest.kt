package com.aungheinmin.notes.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
// SDK 35+ needs JDK 21 under Robolectric; CI runs JDK 17.
@Config(sdk = [34])
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"

    @After
    fun delete() {
        context.deleteDatabase(name)
    }

    /** Builds the database exactly as version [version] of the app made it, from the committed schema file. */
    private fun createVersion(version: Int, fill: SQLiteDatabase.() -> Unit) {
        context.deleteDatabase(name)
        val schema = JSONObject(File("schemas/com.aungheinmin.notes.data.NotesDatabase/$version.json").readText())
            .getJSONObject("database")
        val file = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.fill()
            db.version = version
        }
    }

    @Test
    fun version4RowsGetUidsAndAChangeTime() = runBlocking {
        createVersion(4) {
            execSQL("INSERT INTO folders (id, name) VALUES (1, 'Notes'), (2, 'Work')")
            execSQL("INSERT INTO labels (id, name) VALUES (1, 'Home'), (2, 'Trip')")
            execSQL(
                """
                INSERT INTO notes (id, folderId, body, createdAt, updatedAt, pinned, deletedAt, color, doc, locked) VALUES
                  (1, 1, 'Plan', 100, 200, 0, NULL, 0, NULL, 0),
                  (2, 2, 'Old', 100, 300, 0, 900, 0, NULL, 0)
                """,
            )
            execSQL("INSERT INTO note_labels (noteId, labelId) VALUES (1, 1)")
        }

        val database = NotesDatabase.create(context, name)
        try {
            val dao = database.backupDao()
            val folders = dao.folders()
            assertEquals(DEFAULT_FOLDER_UID, folders.single { it.id == DEFAULT_FOLDER_ID }.uid)
            val uids = folders.map { it.uid } + dao.labels().map { it.uid } + dao.notes().map { it.uid }
            assertEquals(uids.size, uids.toSet().size)
            assertTrue(uids.filter { it != DEFAULT_FOLDER_UID }.all { Regex("[0-9a-f]{32}").matches(it) })
            assertEquals(mapOf(1L to 200L, 2L to 900L), dao.notes().associate { it.id to it.changedAt })
            assertEquals(listOf(NoteLabel(1, 1)), dao.noteLabels())
        } finally {
            database.close()
        }
    }

    @Test
    fun version5RowsStartWithNothingSynced() = runBlocking {
        createVersion(5) {
            execSQL("INSERT INTO folders (id, name, uid) VALUES (1, 'Notes', 'default'), (2, 'Work', 'w')")
            execSQL("INSERT INTO labels (id, name, uid) VALUES (1, 'Home', 'h')")
            execSQL(
                """
                INSERT INTO notes (id, folderId, body, createdAt, updatedAt, pinned, deletedAt, color, doc, locked, uid, changedAt)
                VALUES (1, 2, 'Plan', 100, 200, 0, NULL, 0, NULL, 0, 'n', 200)
                """,
            )
        }

        val database = NotesDatabase.create(context, name)
        try {
            val dao = database.backupDao()
            assertEquals(listOf(0L, 0L), dao.folders().map { it.changedAt })
            assertEquals(listOf("Work"), dao.folders().filter { it.uid == "w" }.map { it.name })
            assertEquals(0L, dao.labels().single().changedAt)
            assertEquals("Plan", dao.notes().single().body)
            assertTrue(database.syncDao().synced().isEmpty())
            assertEquals(null, database.syncDao().meta())
        } finally {
            database.close()
        }
    }

    @Test
    fun version6NotesAreNotPriorityAndSyncReadsFromTheStart() = runBlocking {
        createVersion(6) {
            execSQL("INSERT INTO folders (id, name, uid) VALUES (1, 'Notes', 'default')")
            execSQL(
                """
                INSERT INTO notes (id, folderId, body, createdAt, updatedAt, pinned, deletedAt, color, doc, locked, uid, changedAt)
                VALUES (1, 1, 'Plan', 100, 200, 0, NULL, 0, NULL, 0, 'n', 200)
                """,
            )
            execSQL("INSERT INTO synced (kind, uid, changedAt) VALUES ('note', 'n', 200)")
            execSQL("INSERT INTO sync_meta (id, cursor, lastSyncAt, settingsAt, userId) VALUES (0, 42, 900, 5, 'u1')")
        }

        val database = NotesDatabase.create(context, name)
        try {
            assertEquals(false, database.backupDao().notes().single().priority)
            assertEquals(SyncMeta(cursor = 0, lastSyncAt = 900, settingsAt = 5, userId = "u1"), database.syncDao().meta())
            assertEquals(listOf(SyncedItem("note", "n", 200)), database.syncDao().synced())
        } finally {
            database.close()
        }
    }

    @Test
    fun version7NotesHaveNoBudgetAndSyncReadsFromTheStart() = runBlocking {
        createVersion(7) {
            execSQL("INSERT INTO folders (id, name, uid) VALUES (1, 'Notes', 'default')")
            execSQL(
                """
                INSERT INTO notes (id, folderId, body, createdAt, updatedAt, pinned, deletedAt, color, doc, locked, uid, changedAt, priority)
                VALUES (1, 1, 'Plan', 100, 200, 0, NULL, 3, NULL, 0, 'n', 200, 1)
                """,
            )
            execSQL("INSERT INTO sync_meta (id, cursor, lastSyncAt, settingsAt, userId) VALUES (0, 42, 900, 5, 'u1')")
        }

        val database = NotesDatabase.create(context, name)
        try {
            val note = database.backupDao().notes().single()
            assertEquals(0L, note.budget)
            assertEquals(true to 3, note.priority to note.color)
            assertEquals(200L, note.changedAt)
            assertEquals(SyncMeta(cursor = 0, lastSyncAt = 900, settingsAt = 5, userId = "u1"), database.syncDao().meta())
        } finally {
            database.close()
        }
    }

    @Test
    fun aNewDatabaseNamesItsDefaultFolder() = runBlocking {
        context.deleteDatabase(name)
        val database = NotesDatabase.create(context, name)
        try {
            assertEquals(DEFAULT_FOLDER_UID, database.backupDao().folders().single().uid)
        } finally {
            database.close()
        }
    }
}
