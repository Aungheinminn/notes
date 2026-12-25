package com.aungheinmin.notes.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Seeded when the database is created. It can't be deleted, and notes from deleted folders land here. */
const val DEFAULT_FOLDER_ID = 1L

/** The default folder's stored name; the app shows it translated until it's renamed. */
const val DEFAULT_FOLDER_NAME = "Notes"

/** The same on every phone, so backups from any of them land in each other's default folder. */
const val DEFAULT_FOLDER_UID = "default"

@Entity(tableName = "folders", indices = [Index("uid", unique = true)])
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "") val uid: String = newUid(),
    /** When it was created or renamed, for server sync; 0 for folders from before sync. */
    @ColumnInfo(defaultValue = "0") val changedAt: Long = 0,
)

data class FolderSummary(
    val id: Long,
    val name: String,
    val noteCount: Int,
)
