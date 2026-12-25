package com.aungheinmin.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FolderDao {
    @Query(
        """
        SELECT f.id, f.name,
          (SELECT COUNT(*) FROM notes n WHERE n.folderId = f.id AND n.deletedAt IS NULL AND n.locked = 0) AS noteCount
        FROM folders f
        ORDER BY f.id != $DEFAULT_FOLDER_ID, f.name COLLATE NOCASE, f.id
        """
    )
    abstract fun observeSummaries(): Flow<List<FolderSummary>>

    @Query("SELECT * FROM folders WHERE id = :id")
    abstract fun observe(id: Long): Flow<Folder?>

    @Insert
    abstract suspend fun insert(folder: Folder): Long

    @Query("UPDATE folders SET name = :name, changedAt = :at WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String, at: Long)

    @Query("UPDATE notes SET deletedAt = :at, changedAt = :at WHERE folderId = :folderId AND deletedAt IS NULL")
    protected abstract suspend fun trashNotesIn(folderId: Long, at: Long)

    @Query("UPDATE notes SET folderId = $DEFAULT_FOLDER_ID WHERE folderId = :folderId")
    protected abstract suspend fun moveNotesToDefault(folderId: Long)

    @Query("DELETE FROM folders WHERE id = :id")
    protected abstract suspend fun deleteRow(id: Long)

    /**
     * Moves the folder's notes to Recently deleted instead of cascading them away, and parks them in the default
     * folder so restoring one has somewhere to go.
     */
    @Transaction
    open suspend fun delete(id: Long, at: Long) {
        if (id == DEFAULT_FOLDER_ID) return
        trashNotesIn(id, at)
        moveNotesToDefault(id)
        deleteRow(id)
    }
}
