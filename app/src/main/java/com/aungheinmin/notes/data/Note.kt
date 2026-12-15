package com.aungheinmin.notes.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(entity = Folder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("folderId")],
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long = DEFAULT_FOLDER_ID,
    /** The first line is the title, like Apple Notes; there is no separate title column. */
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val deletedAt: Long? = null,
)

/** The first non-blank line, or null when the note is empty. */
fun noteTitle(body: String): String? =
    body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

/** The first non-blank line after the title, or null when there is none. */
fun notePreview(body: String): String? =
    body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.drop(1).firstOrNull()
