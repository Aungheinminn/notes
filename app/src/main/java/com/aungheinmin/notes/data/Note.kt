package com.aungheinmin.notes.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(entity = Folder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("folderId"), Index("uid", unique = true)],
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
    /** An index into [NoteColor]; 0 is Default, no color. */
    @ColumnInfo(defaultValue = "0") val color: Int = 0,
    /**
     * Rich content (styles, tables, drawings) as JSON, or null for a plain note. [body] always holds the plain
     * text too, so search, titles and previews never need to parse this.
     */
    val doc: String? = null,
    /** Hidden from every list, count and search; only the Locked notes list shows it. */
    @ColumnInfo(defaultValue = "0") val locked: Boolean = false,
    /** Names the note across phones, since [id] is only unique on one phone. */
    @ColumnInfo(defaultValue = "") val uid: String = newUid(),
    /**
     * When anything about the note last changed: text, pin, priority, budget, color, labels, folder, lock or trash. [updatedAt]
     * only moves for text, because lists sort by it; merging a backup needs to know about the rest too.
     */
    @ColumnInfo(defaultValue = "0") val changedAt: Long = updatedAt,
    /** Goes to the server before other notes. Locking hides the note from the Priority sync list but keeps this. */
    @ColumnInfo(defaultValue = "0") val priority: Boolean = false,
    /** In hundredths of a kyat, as Kashy stores money; 0 is no budget. Never read from the text. Locking hides it but keeps it. */
    @ColumnInfo(defaultValue = "0") val budget: Long = 0,
)

fun newUid(): String = UUID.randomUUID().toString().replace("-", "")

/** The first non-blank line, or null when the note is empty. */
fun noteTitle(body: String): String? =
    body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }

/** The first non-blank line after the title, or null when there is none. */
fun notePreview(body: String): String? =
    body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.drop(1).firstOrNull()

/**
 * The text under a note card's title: the lines after the title, checklist boxes dropped, joined with " · ". While
 * searching, a match that isn't in the title or the first of those lines moves the preview to start at its line,
 * so the card shows why it matched. Null when the note has nothing after the title.
 */
fun cardPreview(body: String, query: String = ""): String? {
    val lines = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val rest = lines.drop(1).map { it.removePrefix(UNCHECKED_PREFIX).removePrefix(CHECKED_PREFIX).trim() }
        .filter { it.isNotEmpty() }
    if (rest.isEmpty()) return null
    val q = query.trim()
    var from = 0
    if (q.isNotEmpty() && !lines[0].contains(q, ignoreCase = true) && !rest[0].contains(q, ignoreCase = true)) {
        from = rest.indexOfFirst { it.contains(q, ignoreCase = true) }.coerceAtLeast(0)
    }
    return rest.drop(from).joinToString(" · ")
}

/** Where [query] appears in [text], ignoring case, as non-overlapping ranges. */
fun matchRanges(text: String, query: String): List<IntRange> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val ranges = mutableListOf<IntRange>()
    var at = text.indexOf(q, ignoreCase = true)
    while (at >= 0) {
        ranges += at until at + q.length
        at = text.indexOf(q, at + q.length, ignoreCase = true)
    }
    return ranges
}
