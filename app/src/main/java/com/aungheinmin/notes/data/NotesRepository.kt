package com.aungheinmin.notes.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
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
 * recreated. With a [vault], locked notes are stored sealed and come out of here readable only while it is open;
 * without one (in tests) they are only hidden. [kashyNames] takes a note's name off its payments in Kashy while it is locked.
 */
class NotesRepository(
    database: NotesDatabase,
    val scope: CoroutineScope,
    private val vault: Vault? = null,
    private val kashyNames: KashyNames? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val notes = database.noteDao()
    private val folders = database.folderDao()
    private val labels = database.labelDao()
    private val drafts = mutableMapOf<String, NoteDraft>()

    fun folderSummaries(): Flow<List<FolderSummary>> = folders.observeSummaries()
    fun folder(id: Long): Flow<Folder?> = folders.observe(id)
    /** The Locked notes list matches [query] after opening each note, since the stored text is sealed. */
    fun notes(folderId: Long?, query: String, labelId: Long? = null, locked: Boolean = false, priority: Boolean = false): Flow<List<Note>> =
        if (!locked) {
            notes.observeNotes(folderId, labelId, likePattern(query), false, priority)
        } else {
            val q = query.trim()
            notes.observeNotes(folderId, labelId, "", true, priority)
                .map { rows -> rows.mapNotNull(::reveal).filter { q.isEmpty() || it.body.contains(q, ignoreCase = true) } }
                .flowOn(Dispatchers.Default)
        }
    fun note(id: Long): Flow<Note?> = notes.observe(id).map { it?.let(::reveal) }
    fun noteCount(): Flow<Int> = notes.observeCount()
    fun priorityCount(): Flow<Int> = notes.observePriorityCount()

    /** Live notes per color, in palette order, with 0 for colors no note uses. Default is left out. */
    fun colorCounts(): Flow<List<Pair<NoteColor, Int>>> = notes.observeColorCounts().map { rows ->
        val counts = rows.associate { it.color to it.count }
        filterChipColors.map { it to (counts[it.ordinal] ?: 0) }
    }
    fun deleted(): Flow<List<Note>> = notes.observeDeleted()
    fun deletedCount(): Flow<Int> = notes.observeDeletedCount()

    suspend fun createFolder(name: String): Long = folders.insert(Folder(name = name.trim(), changedAt = clock()))
    suspend fun renameFolder(id: Long, name: String) = folders.rename(id, name.trim(), clock())
    suspend fun deleteFolder(id: Long) = folders.delete(id, clock())

    fun labelSummaries(): Flow<List<LabelSummary>> = labels.observeSummaries()
    fun label(id: Long): Flow<Label?> = labels.observe(id)

    /** Each note's labels by name, for note cards and the editor. */
    fun noteLabels(): Flow<Map<Long, List<NoteLabelName>>> = labels.observeNoteLabels().map { rows -> rows.groupBy { it.noteId } }

    /** Whether another label already has [name], ignoring case. */
    suspend fun labelNameTaken(name: String, except: Long = 0): Boolean = labels.findByName(name.trim(), except) != null

    /** Null when the name is taken. */
    suspend fun createLabel(name: String): Long? =
        if (labelNameTaken(name)) null else labels.insert(Label(name = name.trim(), changedAt = clock()))

    suspend fun renameLabel(id: Long, name: String) {
        if (!labelNameTaken(name, except = id)) labels.rename(id, name.trim(), clock())
    }

    suspend fun deleteLabel(id: Long) = labels.delete(id, clock())
    suspend fun setLabel(noteId: Long, labelId: Long, on: Boolean) {
        if (on) labels.attach(noteId, labelId) else labels.detach(noteId, labelId)
        labels.touchNote(noteId, clock())
    }

    suspend fun get(id: Long): Note? = notes.get(id)?.let(::reveal)

    suspend fun createNote(folderId: Long, body: String, doc: String? = null, locked: Boolean = false, uid: String = newUid()): Long {
        val now = clock()
        val sealed = if (locked) vault?.seal(body, doc) else null
        return notes.insert(
            Note(folderId = folderId, body = sealed?.body ?: body, doc = sealed?.doc ?: doc, createdAt = now, updatedAt = now, locked = locked, uid = uid),
        )
    }

    /**
     * [doc] null makes the note plain again; see [Note.doc]. A locked note is sealed again, and left alone while
     * the vault is closed rather than ever being written out readable.
     */
    suspend fun saveContent(id: Long, body: String, doc: String?) {
        val raw = notes.get(id) ?: return
        val v = vault
        if (raw.locked && v != null && Vault.isSealed(raw.body)) {
            val current = v.open(raw.body, raw.doc) ?: return
            if (current == body to doc) return
            val sealed = v.seal(body, doc)
            notes.writeContent(id, sealed.body, sealed.doc, clock())
        } else {
            notes.updateContent(id, body, doc, clock())
        }
    }
    suspend fun discard(id: Long) {
        // A locked note reads as empty while the vault is closed; that must never count as left empty.
        if (vault?.isOpen == false && notes.get(id)?.locked == true) return
        notes.discard(id)
    }
    suspend fun setPinned(id: Long, pinned: Boolean) = notes.setPinned(id, pinned, clock())
    suspend fun setPriority(id: Long, priority: Boolean) = notes.setPriority(id, priority, clock())
    suspend fun setBudget(id: Long, budget: Long) = notes.setBudget(id, budget, clock())
    suspend fun setColor(ids: List<Long>, color: NoteColor) = notes.setColor(ids, color.ordinal, clock())
    /**
     * Seals and hides the notes. Needs no PIN: sealing only takes the vault's public key. Returns the notes as they
     * were, for [undoLock].
     */
    suspend fun lock(ids: List<Long>): List<Note> {
        val before = ids.mapNotNull { notes.get(it) }.filter { !it.locked }
        // Noted down first, so being killed part way can't leave a locked note's name readable in Kashy for good.
        kashyNames?.remember(before.map { it.uid }, locked = true)
        before.forEach { note ->
            val sealed = vault?.seal(note.body, note.doc)
            notes.writeLocked(note.id, sealed?.body ?: note.body, sealed?.doc ?: note.doc, true, clock())
        }
        kashyNames?.update(before.map { it.uid }, locked = true)
        return before
    }

    suspend fun undoLock(before: List<Note>) {
        before.forEach { notes.writeLocked(it.id, it.body, it.doc, false, clock()) }
        kashyNames?.update(before.map { it.uid }, locked = false)
    }

    /** Only works while the vault is open; false if a note couldn't be opened. */
    suspend fun unlock(ids: List<Long>): Boolean {
        var all = true
        val unlocked = mutableListOf<String>()
        ids.mapNotNull { notes.get(it) }.filter { it.locked }.forEach { raw ->
            val note = reveal(raw)
            if (note == null) {
                all = false
            } else {
                notes.writeLocked(note.id, note.body, note.doc, false, clock())
                unlocked += note.uid
            }
        }
        kashyNames?.update(unlocked, locked = false)
        return all
    }

    suspend fun setLocked(ids: List<Long>, locked: Boolean) {
        if (locked) lock(ids) else unlock(ids)
    }

    /** A locked note with its text opened, or null while the vault is closed. */
    private fun reveal(note: Note): Note? {
        val v = vault
        if (!note.locked || v == null || !Vault.isSealed(note.body)) return note
        return v.open(note.body, note.doc)?.let { (body, doc) -> note.copy(body = body, doc = doc) }
    }
    suspend fun move(ids: List<Long>, folderId: Long) = notes.move(ids, folderId, clock())
    suspend fun delete(ids: List<Long>) = notes.markDeleted(ids, clock())
    suspend fun restore(ids: List<Long>) = notes.restore(ids, clock())
    suspend fun deleteForever(ids: List<Long>) = notes.deleteForever(ids)
    suspend fun emptyDeleted() = notes.emptyDeleted()
    suspend fun purgeExpired() = notes.purgeDeletedBefore(deletedCutoff(clock()))

    /**
     * Kept here rather than in the editor so the same draft carries on across a rotation; otherwise a note
     * still being inserted when the activity is recreated would be inserted twice.
     */
    fun draft(
        key: String,
        noteId: Long?,
        folderId: Long,
        labelId: Long? = null,
        locked: Boolean = false,
        priority: Boolean = false,
    ): NoteDraft = drafts.getOrPut(key) { NoteDraft(this, noteId, folderId, labelId, locked, priority) }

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
    /** A note started in the Locked notes list is locked from its first save. */
    private val locked: Boolean = false,
    /** A note started in the Priority sync list is a priority note from its first save. */
    private val priority: Boolean = false,
) {
    private val mutex = Mutex()
    /** The uid a note started here gets when it is first saved. */
    val newNoteUid: String = newUid()

    private val _id = MutableStateFlow(noteId)
    val id: StateFlow<Long?> = _id.asStateFlow()

    /**
     * Pin, budget, color and labels chosen before the note has been saved; they are applied when it is first inserted. A
     * note started from a label's list starts with that label.
     */
    data class Unsaved(
        val pinned: Boolean = false,
        val budget: Long = 0,
        val color: NoteColor = NoteColor.DEFAULT,
        val labels: Set<Long> = emptySet(),
    )

    private val _unsaved = MutableStateFlow(Unsaved(labels = setOfNotNull(labelId)))
    val unsaved: StateFlow<Unsaved> = _unsaved.asStateFlow()

    suspend fun setPinned(pinned: Boolean) = mutex.withLock {
        val current = _id.value
        if (current != null) repository.setPinned(current, pinned) else _unsaved.value = _unsaved.value.copy(pinned = pinned)
    }

    suspend fun setBudget(budget: Long) = mutex.withLock {
        val current = _id.value
        if (current != null) repository.setBudget(current, budget) else _unsaved.value = _unsaved.value.copy(budget = budget)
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
            val created = repository.createNote(folderId, body, doc, locked, newNoteUid)
            val unsaved = _unsaved.value
            if (priority) repository.setPriority(created, true)
            if (unsaved.pinned) repository.setPinned(created, true)
            if (unsaved.budget > 0) repository.setBudget(created, unsaved.budget)
            if (unsaved.color != NoteColor.DEFAULT) repository.setColor(listOf(created), unsaved.color)
            unsaved.labels.forEach { repository.setLabel(created, it, true) }
            _id.value = created
        }
    }
}
