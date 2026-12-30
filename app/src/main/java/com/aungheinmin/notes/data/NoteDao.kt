package com.aungheinmin.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    /**
     * [folderId] null means every folder; [labelId] null means any labels, and [priority] keeps only priority notes. [locked] picks the Locked notes list or
     * every other list, never both. [pattern] is already escaped for LIKE with a backslash.
     */
    @Query(
        """
        SELECT * FROM notes
        WHERE deletedAt IS NULL
          AND locked = :locked
          AND (:folderId IS NULL OR folderId = :folderId)
          AND (:labelId IS NULL OR id IN (SELECT noteId FROM note_labels WHERE labelId = :labelId))
          AND (:priority = 0 OR priority = 1)
          AND body LIKE '%' || :pattern || '%' ESCAPE '\'
        ORDER BY pinned DESC, updatedAt DESC, id DESC
        """
    )
    fun observeNotes(folderId: Long?, labelId: Long?, pattern: String, locked: Boolean, priority: Boolean): Flow<List<Note>>

    @Query("SELECT COUNT(*) FROM notes WHERE deletedAt IS NULL AND locked = 0")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notes WHERE deletedAt IS NULL AND locked = 0 AND priority = 1")
    fun observePriorityCount(): Flow<Int>

    @Query(
        """
        SELECT color, COUNT(*) AS count FROM notes
        WHERE deletedAt IS NULL AND locked = 0 AND color != 0
        GROUP BY color ORDER BY color
        """
    )
    fun observeColorCounts(): Flow<List<ColorCount>>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: Long): Flow<Note?>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Query("SELECT * FROM notes WHERE uid = :uid")
    suspend fun byUid(uid: String): Note?

    @Insert
    suspend fun insert(note: Note): Long

    /** Leaves updatedAt alone when nothing changed, so opening a note doesn't move it to the top. */
    @Query(
        """
        UPDATE notes SET body = :body, doc = :doc, updatedAt = :at, changedAt = :at
        WHERE id = :id AND (body != :body OR doc IS NOT :doc)
        """
    )
    suspend fun updateContent(id: Long, body: String, doc: String?, at: Long)

    @Query("UPDATE notes SET pinned = :pinned, changedAt = :at WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, at: Long)

    @Query("UPDATE notes SET priority = :priority, changedAt = :at WHERE id = :id")
    suspend fun setPriority(id: Long, priority: Boolean, at: Long)

    @Query("UPDATE notes SET budget = :budget, changedAt = :at WHERE id = :id AND budget != :budget")
    suspend fun setBudget(id: Long, budget: Long, at: Long)

    @Query("UPDATE notes SET color = :color, changedAt = :at WHERE id IN (:ids)")
    suspend fun setColor(ids: List<Long>, color: Int, at: Long)

    /** Locking and unlocking swap the text for its sealed form, or back, without touching updatedAt. */
    @Query("UPDATE notes SET body = :body, doc = :doc, locked = :locked, changedAt = :at WHERE id = :id")
    suspend fun writeLocked(id: Long, body: String, doc: String?, locked: Boolean, at: Long)

    /** For sealed text, which is new bytes on every save; the caller has already checked the note changed. */
    @Query("UPDATE notes SET body = :body, doc = :doc, updatedAt = :at, changedAt = :at WHERE id = :id")
    suspend fun writeContent(id: Long, body: String, doc: String?, at: Long)

    @Query("UPDATE notes SET folderId = :folderId, changedAt = :at WHERE id IN (:ids)")
    suspend fun move(ids: List<Long>, folderId: Long, at: Long)

    /** For notes left empty, which skip Recently deleted. */
    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun discard(id: Long)

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id DESC")
    fun observeDeleted(): Flow<List<Note>>

    @Query("SELECT COUNT(*) FROM notes WHERE deletedAt IS NOT NULL")
    fun observeDeletedCount(): Flow<Int>

    @Query("UPDATE notes SET deletedAt = :at, changedAt = :at WHERE id IN (:ids)")
    suspend fun markDeleted(ids: List<Long>, at: Long)

    @Query("UPDATE notes SET deletedAt = NULL, changedAt = :at WHERE id IN (:ids)")
    suspend fun restore(ids: List<Long>, at: Long)

    /** Only touches notes already in Recently deleted, so a stale id can never remove a live note. */
    @Query("DELETE FROM notes WHERE id IN (:ids) AND deletedAt IS NOT NULL")
    suspend fun deleteForever(ids: List<Long>)

    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL")
    suspend fun emptyDeleted()

    @Query("DELETE FROM notes WHERE deletedAt < :cutoff")
    suspend fun purgeDeletedBefore(cutoff: Long)
}
