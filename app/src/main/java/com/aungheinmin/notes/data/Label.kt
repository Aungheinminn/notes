package com.aungheinmin.notes.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "labels", indices = [Index("uid", unique = true)])
data class Label(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "") val uid: String = newUid(),
    /** When it was created or renamed, for server sync; 0 for labels from before sync. */
    @ColumnInfo(defaultValue = "0") val changedAt: Long = 0,
)

/**
 * Which notes carry which labels. Kept apart from [Note] so deleting a label only drops its rows here, by the
 * labelId index, and never rewrites the notes themselves.
 */
@Entity(
    tableName = "note_labels",
    primaryKeys = ["noteId", "labelId"],
    foreignKeys = [
        ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["noteId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Label::class, parentColumns = ["id"], childColumns = ["labelId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("labelId")],
)
data class NoteLabel(val noteId: Long, val labelId: Long)

data class LabelSummary(
    val id: Long,
    val name: String,
    val noteCount: Int,
)

data class NoteLabelName(val noteId: Long, val labelId: Long, val name: String)

/** Whether any of [names] contains [query], ignoring case. A blank query matches nothing. */
fun labelsMatch(names: List<String>, query: String): Boolean {
    val q = query.trim()
    return q.isNotEmpty() && names.any { it.contains(q, ignoreCase = true) }
}
