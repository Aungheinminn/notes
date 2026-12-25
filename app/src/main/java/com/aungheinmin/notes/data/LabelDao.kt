package com.aungheinmin.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class LabelDao {
    @Query(
        """
        SELECT l.id, l.name,
          (SELECT COUNT(*) FROM note_labels nl JOIN notes n ON n.id = nl.noteId
           WHERE nl.labelId = l.id AND n.deletedAt IS NULL AND n.locked = 0) AS noteCount
        FROM labels l
        ORDER BY l.name COLLATE NOCASE, l.id
        """
    )
    abstract fun observeSummaries(): Flow<List<LabelSummary>>

    @Query("SELECT * FROM labels WHERE id = :id")
    abstract fun observe(id: Long): Flow<Label?>

    @Query(
        """
        SELECT nl.noteId, l.id AS labelId, l.name FROM note_labels nl JOIN labels l ON l.id = nl.labelId
        ORDER BY l.name COLLATE NOCASE, l.id
        """
    )
    abstract fun observeNoteLabels(): Flow<List<NoteLabelName>>

    @Query("SELECT id FROM labels WHERE name = :name COLLATE NOCASE AND id != :except LIMIT 1")
    abstract suspend fun findByName(name: String, except: Long = 0): Long?

    @Insert
    abstract suspend fun insert(label: Label): Long

    @Query("UPDATE labels SET name = :name, changedAt = :at WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String, at: Long)

    /** Does nothing if the label was deleted meanwhile, such as one picked for a note that wasn't saved yet. */
    @Query("INSERT OR IGNORE INTO note_labels (noteId, labelId) SELECT :noteId, id FROM labels WHERE id = :labelId")
    abstract suspend fun attach(noteId: Long, labelId: Long)

    @Query("DELETE FROM note_labels WHERE noteId = :noteId AND labelId = :labelId")
    abstract suspend fun detach(noteId: Long, labelId: Long)

    @Query("DELETE FROM note_labels WHERE labelId = :id")
    protected abstract suspend fun detachAll(id: Long)

    @Query("UPDATE notes SET changedAt = :at WHERE id IN (SELECT noteId FROM note_labels WHERE labelId = :id)")
    protected abstract suspend fun touchNotesWith(id: Long, at: Long)

    /** Label changes don't touch the notes table, but a backup merge has to see them as a change to the note. */
    @Query("UPDATE notes SET changedAt = :at WHERE id = :noteId")
    abstract suspend fun touchNote(noteId: Long, at: Long)

    @Query("DELETE FROM labels WHERE id = :id")
    protected abstract suspend fun deleteRow(id: Long)

    /** The notes stay as they are; only their links to this label go. */
    @Transaction
    open suspend fun delete(id: Long, at: Long) {
        touchNotesWith(id, at)
        detachAll(id)
        deleteRow(id)
    }
}
