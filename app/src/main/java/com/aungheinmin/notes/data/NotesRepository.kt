package com.aungheinmin.notes.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

const val DELETED_RETENTION_DAYS = 30

fun deletedCutoff(now: Long = System.currentTimeMillis()): Long =
    now - TimeUnit.DAYS.toMillis(DELETED_RETENTION_DAYS.toLong())

/** Whole days left before a deleted note is purged, counting a partial day as one. */
fun daysUntilPurge(deletedAt: Long, now: Long = System.currentTimeMillis()): Int {
    val day = TimeUnit.DAYS.toMillis(1)
    val left = deletedAt + DELETED_RETENTION_DAYS * day - now
    return ((left + day - 1) / day).toInt().coerceAtLeast(0)
}

fun likePattern(query: String): String =
    query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/**
 * [scope] outlives any screen, so a note still saves when its editor is closed mid-write or the activity is
 * recreated.
 */
class NotesRepository(
    database: NotesDatabase,
    val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val notes = database.noteDao()
    private val folders = database.folderDao()
    private val labels = database.labelDao()
    private val drafts = mutableMapOf<String, NoteDraft>()

    fun folderSummaries(): Flow<List<FolderSummary>> = folders.observeSummaries()
    fun folder(id: Long): Flow<Folder?> = folders.observe(id)
    fun notes(folderId: Long?, query: String, labelId: Long? = null): Flow<List<Note>> =
        notes.observeNotes(folderId, labelId, likePattern(query))
    fun note(id: Long): Flow<Note?> = notes.observe(id)
    fun noteCount(): Flow<Int> = notes.observeCount()

    /** Live notes per color, in palette order, leaving out Default and colors no note uses. */
    fun colorCounts(): Flow<List<Pair<NoteColor, Int>>> = notes.observeColorCounts().map { rows ->
        rows.mapNotNull { row -> NoteColor.entries.getOrNull(row.color)?.takeIf { it != NoteColor.DEFAULT }?.let { it to row.count } }
    }
    fun deleted(): Flow<List<Note>> = notes.observeDeleted()
    fun deletedCount(): Flow<Int> = notes.observeDeletedCount()

    suspend fun createFolder(name: String): Long = folders.insert(Folder(name = name.trim()))
    suspend fun renameFolder(id: Long, name: String) = folders.rename(id, name.trim())
    suspend fun deleteFolder(id: Long) = folders.delete(id, clock())

    fun labelSummaries(): Flow<List<LabelSummary>> = labels.observeSummaries()
    fun label(id: Long): Flow<Label?> = labels.observe(id)

    /** Each note's labels by name, for note cards and the editor. */
    fun noteLabels(): Flow<Map<Long, List<NoteLabelName>>> = labels.observeNoteLabels().map { rows -> rows.groupBy { it.noteId } }

    /** Whether another label already has [name], ignoring case. */
    suspend fun labelNameTaken(name: String, except: Long = 0): Boolean = labels.findByName(name.trim(), except) != null

    /** Null when the name is taken. */
    suspend fun createLabel(name: String): Long? =
        if (labelNameTaken(name)) null else labels.insert(Label(name = name.trim()))

    suspend fun renameLabel(id: Long, name: String) {
        if (!labelNameTaken(name, except = id)) labels.rename(id, name.trim())
    }

    suspend fun deleteLabel(id: Long) = labels.delete(id)
    suspend fun setLabel(noteId: Long, labelId: Long, on: Boolean) =
        if (on) labels.attach(noteId, labelId) else labels.detach(noteId, labelId)

    suspend fun get(id: Long): Note? = notes.get(id)

    suspend fun createNote(folderId: Long, body: String, doc: String? = null): Long {
        val now = clock()
        return notes.insert(Note(folderId = folderId, body = body, doc = doc, createdAt = now, updatedAt = now))
    }

    /** [doc] null makes the note plain again; see [Note.doc]. */
    suspend fun saveContent(id: Long, body: String, doc: String?) = notes.updateContent(id, body, doc, clock())
    suspend fun discard(id: Long) = notes.discard(id)
    suspend fun setPinned(id: Long, pinned: Boolean) = notes.setPinned(id, pinned)
    suspend fun setColor(ids: List<Long>, color: NoteColor) = notes.setColor(ids, color.ordinal)
    suspend fun move(ids: List<Long>, folderId: Long) = notes.move(ids, folderId)
    suspend fun delete(ids: List<Long>) = notes.markDeleted(ids, clock())
    suspend fun restore(ids: List<Long>) = notes.restore(ids)
    suspend fun deleteForever(ids: List<Long>) = notes.deleteForever(ids)
    suspend fun emptyDeleted() = notes.emptyDeleted()
    suspend fun purgeExpired() = notes.purgeDeletedBefore(deletedCutoff(clock()))

    /**
     * Kept here rather than in the editor so the same draft carries on across a rotation; otherwise a note
     * still being inserted when the activity is recreated would be inserted twice.
     */
    fun draft(key: String, noteId: Long?, folderId: Long, labelId: Long? = null): NoteDraft =
        drafts.getOrPut(key) { NoteDraft(this, noteId, folderId, labelId) }

    fun releaseDraft(key: String) {
        drafts.remove(key)
    }
}

/** A note being edited. It is only inserted once it has text, so opening the editor and leaving adds nothing. */
class NoteDraft internal constructor(
    private val repository: NotesRepository,
    noteId: Long?,
    private val folderId: Long,
    labelId: Long? = null,
) {
    private val mutex = Mutex()
    private val _id = MutableStateFlow(noteId)
    val id: StateFlow<Long?> = _id.asStateFlow()

    /**
     * Pin, color and labels chosen before the note has been saved; they are applied when it is first inserted. A
     * note started from a label's list starts with that label.
     */
    data class Unsaved(
        val pinned: Boolean = false,
        val color: NoteColor = NoteColor.DEFAULT,
        val labels: Set<Long> = emptySet(),
    )

    private val _unsaved = MutableStateFlow(Unsaved(labels = setOfNotNull(labelId)))
    val unsaved: StateFlow<Unsaved> = _unsaved.asStateFlow()

    suspend fun setPinned(pinned: Boolean) = mutex.withLock {
        val current = _id.value
        if (current != null) repository.setPinned(current, pinned) else _unsaved.value = _unsaved.value.copy(pinned = pinned)
    }

    suspend fun setColor(color: NoteColor) = mutex.withLock {
        val current = _id.value
        if (current != null) repository.setColor(listOf(current), color) else _unsaved.value = _unsaved.value.copy(color = color)
    }

    suspend fun setLabel(labelId: Long, on: Boolean) = mutex.withLock {
        val current = _id.value
        if (current != null) {
            repository.setLabel(current, labelId, on)
        } else {
            val labels = _unsaved.value.labels
            _unsaved.value = _unsaved.value.copy(labels = if (on) labels + labelId else labels - labelId)
        }
    }

    /** [body] and [doc] are always saved together, so the plain text never drifts from the rich content. */
    suspend fun save(body: String, doc: String?) = mutex.withLock { saveLocked(body, doc) }

    /** Saves, and drops the note instead if it was left empty. */
    suspend fun close(body: String, doc: String?) = mutex.withLock {
        val current = _id.value
        if (current != null && body.isBlank()) {
            repository.discard(current)
            _id.value = null
        } else {
            saveLocked(body, doc)
        }
    }

    private suspend fun saveLocked(body: String, doc: String?) {
        val current = _id.value
        if (current != null) {
            repository.saveContent(current, body, doc)
        } else if (body.isNotBlank()) {
            val created = repository.createNote(folderId, body, doc)
            val unsaved = _unsaved.value
            if (unsaved.pinned) repository.setPinned(created, true)
            if (unsaved.color != NoteColor.DEFAULT) repository.setColor(listOf(created), unsaved.color)
            unsaved.labels.forEach { repository.setLabel(created, it, true) }
            _id.value = created
        }
    }
}
