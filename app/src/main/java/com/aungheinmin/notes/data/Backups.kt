package com.aungheinmin.notes.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Turns the database into a [Backup] and merges one back in. Locked notes go both ways still sealed. */
class Backups(private val database: NotesDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = database.backupDao()

    suspend fun hasLockedNotes(): Boolean = dao.hasLockedNotes()

    suspend fun snapshot(vaultKeyId: String?): Backup = database.withTransaction {
        build(vaultKeyId, dao.notes(), dao.folders(), dao.labels(), dao.noteLabels())
    }

    /** The [Backup.fingerprint] of the locked notes as they change; null while there are none. */
    fun lockedFingerprint(): Flow<String?> = combine(
        dao.observeLockedNotes(), dao.observeFolders(), dao.observeLabels(), dao.observeNoteLabels(),
    ) { notes, folders, labels, noteLabels ->
        if (notes.isEmpty()) null else build(null, notes, folders, labels, noteLabels).onlyLocked().fingerprint()
    }

    private fun build(
        vaultKeyId: String?,
        notes: List<Note>,
        folders: List<Folder>,
        labels: List<Label>,
        noteLabels: List<NoteLabel>,
    ): Backup {
        val folderUids = folders.associate { it.id to it.uid }
        val labelUids = labels.associate { it.id to it.uid }
        val labelsOf = noteLabels.groupBy({ it.noteId }, { labelUids[it.labelId] })
        return Backup(
            exportedAt = clock(),
            vaultKeyId = vaultKeyId.takeIf { notes.any { it.locked } },
            folders = folders.map { BackupFolder(it.uid, it.name) },
            labels = labels.map { BackupLabel(it.uid, it.name) },
            notes = notes.map { n ->
                BackupNote(
                    uid = n.uid,
                    folder = folderUids[n.folderId] ?: DEFAULT_FOLDER_UID,
                    body = n.body,
                    doc = n.doc,
                    createdAt = n.createdAt,
                    updatedAt = n.updatedAt,
                    changedAt = n.changedAt,
                    pinned = n.pinned,
                    color = n.color,
                    locked = n.locked,
                    deletedAt = n.deletedAt,
                    labels = labelsOf[n.id].orEmpty().filterNotNull(),
                    priority = n.priority,
                    budget = n.budget,
                )
            },
        )
    }

    /**
     * Notes are matched by uid. When both copies exist, the one changed last wins. If the text was edited in both
     * since this phone last synced ([lastSyncAt]), the losing text is kept as a separate note so neither edit is
     * lost. If one has the later text and the other a later pin, color, budget, folder or the like, the note gets both.
     * Notes in the backup's Recently deleted that this phone never had are skipped
     * when merging. Folders and labels are matched by uid, then by name; a merge keeps this phone's names.
     *
     * Server sync passes when each folder and label was last changed ([folderTimes], [labelTimes]), so a newer name
     * wins there too, and the uids the server already knows ([keepUids]), which must never be renamed to another uid
     * by a name match. It also passes the notes only one side changed ([oneSided]), where the later copy just wins.
     */
    suspend fun restore(
        backup: Backup,
        mode: RestoreMode,
        lastSyncAt: Long,
        folderTimes: Map<String, Long> = emptyMap(),
        labelTimes: Map<String, Long> = emptyMap(),
        keepUids: Set<String> = emptySet(),
        oneSided: Set<String> = emptySet(),
    ): RestoreSummary = database.withTransaction {
        if (mode == RestoreMode.REPLACE) {
            dao.deleteAllNotes()
            dao.deleteAllLabels()
            dao.deleteFoldersButDefault()
        }
        val folderIds = matchFolders(backup.folders, rename = mode == RestoreMode.REPLACE, folderTimes, keepUids)
        val labelIds = matchLabels(backup.labels, labelTimes, keepUids)
        val local = dao.notes().associateBy { it.uid }
        val localLabels = dao.noteLabels().groupBy({ it.noteId }, { it.labelId })
        var added = 0
        var updated = 0
        var conflicts = 0
        for (theirs in backup.notes) {
            val folderId = folderIds[theirs.folder] ?: DEFAULT_FOLDER_ID
            val labels = theirs.labels.mapNotNull { labelIds[it] }
            val mine = local[theirs.uid]
            val note = theirs.toNote(
                folderId,
                priority = theirs.priority ?: mine?.priority ?: false,
                budget = theirs.budget ?: mine?.budget ?: 0L,
            )
            if (mine == null) {
                if (mode == RestoreMode.MERGE && theirs.deletedAt != null) continue
                insert(note, labels)
                added++
                continue
            }
            if (theirs.changedAt == mine.changedAt) continue
            val theirsNewer = theirs.changedAt > mine.changedAt
            val textsDiffer = theirs.uid !in oneSided && mine.deletedAt == null && theirs.deletedAt == null &&
                !sameText(mine, note)
            // Sealed text changes when the note is locked or gets a new key, which updatedAt doesn't show.
            val sealed = mine.locked || theirs.locked
            val bothEdited = textsDiffer &&
                (if (sealed) mine.changedAt else mine.updatedAt) > lastSyncAt &&
                (if (sealed) theirs.changedAt else theirs.updatedAt) > lastSyncAt
            val laterText = if (theirs.updatedAt > mine.updatedAt) note else mine
            if (textsDiffer && !sealed && !bothEdited && theirs.updatedAt != mine.updatedAt && (laterText === note) != theirsNewer) {
                val rest = if (theirsNewer) note else mine
                // Newer than both, so every phone takes the joined note over the copy it has.
                val changedAt = maxOf(mine.changedAt, theirs.changedAt) + 1
                dao.updateNote(rest.copy(id = mine.id, body = laterText.body, doc = laterText.doc, updatedAt = laterText.updatedAt, changedAt = changedAt))
                if (theirsNewer) {
                    dao.clearLabels(mine.id)
                    dao.insertNoteLabels(labels.map { NoteLabel(mine.id, it) })
                }
                updated++
                continue
            }
            if (bothEdited) {
                conflicts++
                if (theirsNewer) {
                    insert(mine.copy(id = 0, uid = newUid()), localLabels[mine.id].orEmpty())
                } else {
                    insert(note.copy(uid = newUid()), labels)
                }
            }
            if (theirsNewer) {
                dao.updateNote(note.copy(id = mine.id))
                dao.clearLabels(mine.id)
                dao.insertNoteLabels(labels.map { NoteLabel(mine.id, it) })
                updated++
            }
        }
        RestoreSummary(added, updated, conflicts)
    }

    /** Whether two versions read the same. Blank ends and how the formatting is written down don't show, so they don't count. */
    private fun sameText(a: Note, b: Note): Boolean =
        (a.body == b.body && a.doc == b.doc) || (!a.locked && !b.locked && shownLines(a) == shownLines(b))

    private fun shownLines(note: Note): List<RichLine> = loadRichDoc(note.body, note.doc).lines
        .map { line ->
            val text = line.text.trimEnd()
            if (line.embed != null || text.length == line.text.length) line else line.copy(text = text, marks = line.marks.take(text.length))
        }
        .dropLastWhile { it.embed == null && it.text.isEmpty() && it.list == null && it.check == null }

    /** Runs every locked note's sealed text through [transform], for when the vault's key pair changes. */
    suspend fun reseal(transform: (String) -> String) = database.withTransaction {
        dao.lockedNotes().forEach { note ->
            val body = transform(note.body)
            if (body != note.body) dao.writeSealedBody(note.id, body)
        }
    }

    /**
     * Each locked note [transform] gives new sealed text for. Its sync time moves on so other phones take this copy,
     * while the time lists sort by stays.
     */
    suspend fun rekey(transform: (body: String, doc: String?) -> Vault.Sealed?) = database.withTransaction {
        val now = clock()
        dao.lockedNotes().forEach { note ->
            val sealed = transform(note.body, note.doc) ?: return@forEach
            dao.writeSealed(note.id, sealed.body, sealed.doc, maxOf(now, note.changedAt + 1))
        }
    }

    private suspend fun insert(note: Note, labels: List<Long>) {
        val id = dao.insertNote(note)
        dao.insertNoteLabels(labels.map { NoteLabel(id, it) })
    }

    /** Remote uid to local folder id. A folder matched by name takes the backup's uid, so later merges match. */
    private suspend fun matchFolders(
        folders: List<BackupFolder>,
        rename: Boolean,
        times: Map<String, Long>,
        keepUids: Set<String>,
    ): Map<String, Long> {
        val local = dao.folders()
        val remoteUids = folders.map { it.uid }.toSet()
        val ids = mutableMapOf<String, Long>()
        for (f in folders) {
            val match = local.firstOrNull { it.uid == f.uid }
                ?: local.firstOrNull {
                    it.name.equals(f.name, ignoreCase = true) && it.uid !in remoteUids && it.uid !in keepUids && it.id !in ids.values
                }
            val at = times[f.uid]
            if (match == null) {
                ids[f.uid] = dao.insertFolder(Folder(name = f.name, uid = f.uid, changedAt = at ?: 0))
                continue
            }
            if (match.uid != f.uid) dao.setFolderUid(match.id, f.uid)
            if (at != null && at > match.changedAt) {
                dao.renameFolderAt(match.id, f.name, at)
            } else if (rename && match.name != f.name) {
                dao.renameFolder(match.id, f.name)
            }
            ids[f.uid] = match.id
        }
        return ids
    }

    private suspend fun matchLabels(labels: List<BackupLabel>, times: Map<String, Long>, keepUids: Set<String>): Map<String, Long> {
        val local = dao.labels()
        val remoteUids = labels.map { it.uid }.toSet()
        val ids = mutableMapOf<String, Long>()
        for (l in labels) {
            val match = local.firstOrNull { it.uid == l.uid }
                ?: local.firstOrNull {
                    it.name.equals(l.name, ignoreCase = true) && it.uid !in remoteUids && it.uid !in keepUids && it.id !in ids.values
                }
            val at = times[l.uid]
            if (match == null) {
                ids[l.uid] = dao.insertLabel(Label(name = l.name, uid = l.uid, changedAt = at ?: 0))
                continue
            }
            if (match.uid != l.uid) dao.setLabelUid(match.id, l.uid)
            if (at != null && at > match.changedAt) dao.renameLabelAt(match.id, l.name, at)
            ids[l.uid] = match.id
        }
        return ids
    }

    private fun BackupNote.toNote(folderId: Long, priority: Boolean, budget: Long) = Note(
        folderId = folderId,
        body = body,
        doc = doc,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pinned = pinned,
        deletedAt = deletedAt,
        color = color,
        locked = locked,
        uid = uid,
        changedAt = changedAt,
        priority = priority,
        budget = budget,
    )
}
