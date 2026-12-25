package com.aungheinmin.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Raw reads and writes for taking and restoring backups; [Backups] wraps them in transactions. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM folders ORDER BY id")
    suspend fun folders(): List<Folder>

    @Query("SELECT * FROM labels ORDER BY id")
    suspend fun labels(): List<Label>

    @Query("SELECT * FROM notes ORDER BY id")
    suspend fun notes(): List<Note>

    @Query("SELECT * FROM note_labels")
    suspend fun noteLabels(): List<NoteLabel>

    @Query("SELECT * FROM notes WHERE locked = 1")
    suspend fun lockedNotes(): List<Note>

    @Query("SELECT * FROM notes WHERE locked = 1 ORDER BY id")
    fun observeLockedNotes(): Flow<List<Note>>

    @Query("SELECT * FROM folders ORDER BY id")
    fun observeFolders(): Flow<List<Folder>>

    @Query("SELECT * FROM labels ORDER BY id")
    fun observeLabels(): Flow<List<Label>>

    @Query("SELECT * FROM note_labels")
    fun observeNoteLabels(): Flow<List<NoteLabel>>

    @Query("SELECT EXISTS(SELECT 1 FROM notes WHERE locked = 1)")
    suspend fun hasLockedNotes(): Boolean

    @Insert
    suspend fun insertFolder(folder: Folder): Long

    @Insert
    suspend fun insertLabel(label: Label): Long

    @Insert
    suspend fun insertNote(note: Note): Long

    @Update
    suspend fun updateNote(note: Note)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNoteLabels(rows: List<NoteLabel>)

    @Query("UPDATE folders SET uid = :uid WHERE id = :id")
    suspend fun setFolderUid(id: Long, uid: String)

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: Long, name: String)

    @Query("UPDATE folders SET name = :name, changedAt = :changedAt WHERE id = :id")
    suspend fun renameFolderAt(id: Long, name: String, changedAt: Long)

    @Query("UPDATE labels SET uid = :uid WHERE id = :id")
    suspend fun setLabelUid(id: Long, uid: String)

    @Query("UPDATE labels SET name = :name, changedAt = :changedAt WHERE id = :id")
    suspend fun renameLabelAt(id: Long, name: String, changedAt: Long)

    @Query("DELETE FROM note_labels WHERE noteId = :noteId")
    suspend fun clearLabels(noteId: Long)

    /** Only the sealed text changes; nothing about the note moves in any list. */
    @Query("UPDATE notes SET body = :body WHERE id = :id")
    suspend fun writeSealedBody(id: Long, body: String)

    @Query("UPDATE notes SET body = :body, doc = :doc, changedAt = :changedAt WHERE id = :id")
    suspend fun writeSealed(id: Long, body: String, doc: String?, changedAt: Long)

    @Query("DELETE FROM notes")
    suspend fun deleteAllNotes()

    @Query("DELETE FROM labels")
    suspend fun deleteAllLabels()

    @Query("DELETE FROM folders WHERE id != $DEFAULT_FOLDER_ID")
    suspend fun deleteFoldersButDefault()
}
