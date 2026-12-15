package com.aungheinmin.notes.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Seeded when the database is created. It can't be deleted, and notes from deleted folders land here. */
const val DEFAULT_FOLDER_ID = 1L

@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

data class FolderSummary(
    val id: Long,
    val name: String,
    val noteCount: Int,
)
