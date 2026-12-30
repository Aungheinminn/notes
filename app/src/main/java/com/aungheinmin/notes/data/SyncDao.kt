package com.aungheinmin.notes.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A folder, label or note as the server last had it: [changedAt] is the version this phone sent or received. A
 * local row whose changedAt differs has changes to send, and a row here with nothing left on the phone (or only a
 * locked note) was deleted for good or locked since, so its tombstone has to go up.
 */
@Entity(tableName = "synced", primaryKeys = ["kind", "uid"])
data class SyncedItem(val kind: String, val uid: String, val changedAt: Long)

/**
 * The single row of server sync state. [cursor] is where the next pull starts, [lastSyncAt] when the last complete
 * sync started, and [settingsAt] the version of the synced settings the server has. [userId] is the server account
 * all of it, and the [SyncedItem] rows, belong to; it survives signing out so the same account carries on after.
 */
@Entity(tableName = "sync_meta")
data class SyncMeta(
    @PrimaryKey val id: Int = 0,
    val cursor: Long = 0,
    val lastSyncAt: Long = 0,
    val settingsAt: Long = 0,
    val userId: String? = null,
)

@Dao
interface SyncDao {
    @Query("SELECT * FROM synced")
    suspend fun synced(): List<SyncedItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSynced(items: List<SyncedItem>)

    @Query("DELETE FROM synced WHERE kind = :kind AND uid = :uid")
    suspend fun dropSynced(kind: String, uid: String)

    @Query("DELETE FROM synced WHERE kind = :kind")
    suspend fun dropSyncedKind(kind: String)

    @Query("DELETE FROM synced")
    suspend fun clearSynced()

    @Query("SELECT * FROM sync_meta WHERE id = 0")
    suspend fun meta(): SyncMeta?

    @Query("SELECT * FROM sync_meta WHERE id = 0")
    fun observeMeta(): Flow<SyncMeta?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(meta: SyncMeta)

    @Query("DELETE FROM sync_meta")
    suspend fun clearMeta()

    /** Whether anything here differs from what the server last had; the same test [ServerSync] uses to pick what to send. */
    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM notes n WHERE n.locked = 0
                        AND n.changedAt IS NOT (SELECT s.changedAt FROM synced s WHERE s.kind = 'note' AND s.uid = n.uid))
            OR EXISTS(SELECT 1 FROM notes n JOIN synced s ON s.kind = 'note' AND s.uid = n.uid WHERE n.locked = 1)
            OR EXISTS(SELECT 1 FROM folders f
                        WHERE f.changedAt IS NOT (SELECT s.changedAt FROM synced s WHERE s.kind = 'folder' AND s.uid = f.uid))
            OR EXISTS(SELECT 1 FROM labels l
                        WHERE l.changedAt IS NOT (SELECT s.changedAt FROM synced s WHERE s.kind = 'label' AND s.uid = l.uid))
            OR EXISTS(SELECT 1 FROM synced s
                        WHERE (s.kind = 'note' AND s.uid NOT IN (SELECT uid FROM notes))
                           OR (s.kind = 'folder' AND s.uid NOT IN (SELECT uid FROM folders))
                           OR (s.kind = 'label' AND s.uid NOT IN (SELECT uid FROM labels)))
        """
    )
    fun observeHasChanges(): Flow<Boolean>

    @Query("SELECT * FROM notes WHERE uid = :uid")
    suspend fun noteByUid(uid: String): Note?

    @Query("SELECT * FROM folders WHERE uid = :uid")
    suspend fun folderByUid(uid: String): Folder?

    @Query("SELECT * FROM labels WHERE uid = :uid")
    suspend fun labelByUid(uid: String): Label?

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("UPDATE notes SET priority = :priority WHERE id = :id")
    suspend fun takePriority(id: Long, priority: Boolean)

    @Query("UPDATE notes SET budget = :budget WHERE id = :id")
    suspend fun takeBudget(id: Long, budget: Long)

    @Query("UPDATE notes SET folderId = $DEFAULT_FOLDER_ID WHERE folderId = :folderId")
    suspend fun moveNotesToDefault(folderId: Long)

    @Query("DELETE FROM folders WHERE id = :id AND id != $DEFAULT_FOLDER_ID")
    suspend fun deleteFolder(id: Long)

    @Query("DELETE FROM note_labels WHERE labelId = :labelId")
    suspend fun detachLabel(labelId: Long)

    @Query("DELETE FROM labels WHERE id = :id")
    suspend fun deleteLabel(id: Long)
}
