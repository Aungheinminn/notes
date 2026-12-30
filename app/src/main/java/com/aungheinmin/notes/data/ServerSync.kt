package com.aungheinmin.notes.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The settings that follow the account rather than the phone. */
interface SyncedSettings {
    /** When one of [syncedValues] was last changed on this phone or taken from the server; 0 if never. */
    val syncedChangedAt: Long
    val syncedChangedAtFlow: Flow<Long>

    fun syncedValues(): Map<String, Any>

    /** Takes the values it knows, keeps the rest to send back in [syncedValues], and stores [changedAt] as their version. */
    fun applySynced(values: Map<String, Any>, changedAt: Long)
}

data class SyncInfo(val lastSyncAt: Long?, val hasChanges: Boolean)

/**
 * Syncs the normal notes, folders, labels and [settings] with the Notes server through `POST /api/sync`. Each sync
 * first pulls what changed since the stored cursor, merging it the way a Drive restore merges ([Backups.restore]),
 * then pushes what changed here in batches of about [maxBatchBytes], and only then stores the new cursor. Priority
 * notes go before the other notes, so they are the ones saved when the server runs out of space part way.
 * Locked notes never go to the server: locking a note the server has sends its tombstone instead.
 */
class ServerSync(
    private val database: NotesDatabase,
    private val transport: SyncTransport,
    private val settings: SyncedSettings,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxBatchBytes: Int = MAX_BATCH_BYTES,
) {
    private val dao = database.syncDao()
    private val backupDao = database.backupDao()
    private val backups = Backups(database, clock)

    /** When the last sync went through, and whether anything here has changed since that the server doesn't have. */
    fun info(): Flow<SyncInfo> = combine(dao.observeMeta(), dao.observeHasChanges(), settings.syncedChangedAtFlow) { meta, changes, settingsAt ->
        SyncInfo(meta?.lastSyncAt?.takeIf { it > 0 }, changes || settingsAt > (meta?.settingsAt ?: 0))
    }

    /**
     * Makes the stored sync state [userId]'s. Kept when it already is, so whatever was deleted for good while signed
     * out still goes up as a tombstone; otherwise, including state nobody's name is on, it is dropped and the next
     * sync starts from the beginning. Notes stay as they are either way.
     */
    suspend fun claim(userId: String): SyncMeta = database.withTransaction {
        val meta = dao.meta()
        if (meta?.userId == userId) return@withTransaction meta
        dao.clearSynced()
        SyncMeta(userId = userId).also { dao.putMeta(it) }
    }

    /**
     * Drops all sync state, account tag included, for an account deleted on the server: nothing it had is sent as
     * a deletion later, and whoever signs in next starts from the beginning.
     */
    suspend fun forget(): Unit = database.withTransaction {
        dao.clearSynced()
        dao.clearMeta()
    }

    // Building and parsing a few megabytes of JSON would hold up the main thread the triggers run on.
    suspend fun sync(token: String, userId: String) = withContext(Dispatchers.Default) {
        val startedAt = clock()
        val meta = claim(userId)
        val run = Run(token, meta.cursor, meta.lastSyncAt, meta.settingsAt)

        var pulled = run.exchange(SyncRequest(since = run.cursor))
        while (pulled.more) pulled = pulled.followedBy(run.exchange(SyncRequest(since = run.cursor)))
        run.apply(pulled)

        var more = false
        for (batch in inPushOrder(pending(run.settingsAt)).flatMap { batches(it, maxBatchBytes) }) {
            dao.putSynced(batch.notes.map { SyncedItem(SyncKind.NOTE_SENDING, it.uid, it.changedAt) })
            val response = run.exchange(batch.copy(since = run.cursor))
            recordSent(batch, run)
            run.apply(response)
            more = response.more
        }
        while (more) {
            val response = run.exchange(SyncRequest(since = run.cursor))
            run.apply(response)
            more = response.more
        }
        dao.dropSyncedKind(SyncKind.NOTE_SENDING)
        dao.putMeta(SyncMeta(cursor = run.cursor, lastSyncAt = startedAt, settingsAt = run.settingsAt, userId = userId))
    }

    private inner class Run(val token: String, var cursor: Long, val lastSyncAt: Long, var settingsAt: Long) {
        /** Notes sent in this run, which the server may have turned down for a later change from another phone. */
        val sentNotes = mutableSetOf<String>()

        suspend fun exchange(request: SyncRequest): SyncResponse {
            val response = SyncResponse.parse(transport.post(token, request.toJson()))
            if (response.more && response.cursor <= request.since) throw SyncFormatException("Sync cursor didn't move")
            cursor = response.cursor
            return response
        }

        suspend fun apply(response: SyncResponse) {
            applyItems(response, lastSyncAt, sentNotes)
            val remote = response.settings ?: return
            if (remote.changedAt > settings.syncedChangedAt) settings.applySynced(remote.values, remote.changedAt)
            settingsAt = maxOf(settingsAt, remote.changedAt)
        }
    }

    private suspend fun syncedByKind(): Map<String, Map<String, Long>> =
        dao.synced().groupBy { it.kind }.mapValues { (_, rows) -> rows.associate { it.uid to it.changedAt } }

    /** Everything that differs from what the server last had, as one request to split with [batches]. */
    internal suspend fun pending(settingsAt: Long): SyncRequest = database.withTransaction {
        val synced = syncedByKind()
        val sentFolders = synced[SyncKind.FOLDER].orEmpty()
        val sentLabels = synced[SyncKind.LABEL].orEmpty()
        val sentNotes = synced[SyncKind.NOTE].orEmpty()
        val folders = backupDao.folders()
        val labels = backupDao.labels()
        val notes = backupDao.notes()
        val folderUids = folders.associate { it.id to it.uid }
        val labelUids = labels.associate { it.id to it.uid }
        val labelsOf = backupDao.noteLabels().groupBy({ it.noteId }, { labelUids[it.labelId] })
        val notesByUid = notes.associateBy { it.uid }
        val deleted = buildList {
            sentFolders.forEach { (uid, at) -> if (folders.none { it.uid == uid }) add(SyncDeleted(SyncKind.FOLDER, uid, at)) }
            sentLabels.forEach { (uid, at) -> if (labels.none { it.uid == uid }) add(SyncDeleted(SyncKind.LABEL, uid, at)) }
            sentNotes.forEach { (uid, at) ->
                val note = notesByUid[uid]
                // Deleted for good: only the version the server had goes, so a later edit from another phone wins.
                if (note == null) add(SyncDeleted(SyncKind.NOTE, uid, at))
                else if (note.locked) add(SyncDeleted(SyncKind.NOTE, uid, maxOf(note.changedAt, at)))
            }
        }
        SyncRequest(
            since = 0,
            folders = folders.filter { sentFolders[it.uid] != it.changedAt }.map { SyncFolder(it.uid, it.name.withoutNul(), it.changedAt) },
            labels = labels.filter { sentLabels[it.uid] != it.changedAt }.map { SyncLabel(it.uid, it.name.withoutNul(), it.changedAt) },
            notes = notes.filter { !it.locked && sentNotes[it.uid] != it.changedAt }.map { n ->
                SyncNote(
                    uid = n.uid,
                    folderUid = folderUids[n.folderId] ?: DEFAULT_FOLDER_UID,
                    body = n.body.withoutNul(),
                    doc = n.doc?.withoutNul(),
                    pinned = n.pinned,
                    color = n.color,
                    createdAt = n.createdAt,
                    updatedAt = n.updatedAt,
                    changedAt = n.changedAt,
                    deletedAt = n.deletedAt,
                    labelUids = labelsOf[n.id].orEmpty().filterNotNull().sorted(),
                    priority = n.priority,
                    budget = n.budget,
                )
            },
            deleted = deleted,
            settings = settings.syncedChangedAt.takeIf { it > settingsAt }?.let { SyncSettings(settings.syncedValues(), it) },
        )
    }

    private suspend fun recordSent(batch: SyncRequest, run: Run) = database.withTransaction {
        dao.putSynced(
            batch.folders.map { SyncedItem(SyncKind.FOLDER, it.uid, it.changedAt) } +
                batch.labels.map { SyncedItem(SyncKind.LABEL, it.uid, it.changedAt) } +
                batch.notes.map { SyncedItem(SyncKind.NOTE, it.uid, it.changedAt) },
        )
        run.sentNotes += batch.notes.map { it.uid }
        batch.deleted.forEach { dao.dropSynced(it.kind, it.uid) }
        batch.settings?.let { run.settingsAt = maxOf(run.settingsAt, it.changedAt) }
    }

    /**
     * Merges what the server sent. Tombstones remove what this phone hasn't changed since; a locked note is never
     * removed. Items this phone deleted for good since the server last had them are left out, unless another phone
     * changed them after, the same way a Drive merge keeps deleted things deleted. [sentNotes] are the uids sent in
     * this run.
     */
    internal suspend fun applyItems(response: SyncResponse, lastSyncAt: Long, sentNotes: Set<String> = emptySet()) = database.withTransaction {
        response.deleted.forEach { applyDeleted(it) }
        val synced = syncedByKind()
        val localFolders = backupDao.folders()
        val localLabels = backupDao.labels()
        val localNotes = backupDao.notes().associateBy { it.uid }
        val folderUidsHere = localFolders.map { it.uid }.toSet()
        val labelUidsHere = localLabels.map { it.uid }.toSet()
        fun goneHere(kind: String, uid: String, here: Boolean, changedAt: Long) = !here && synced[kind]?.get(uid) == changedAt
        val folders = response.folders.filter { !goneHere(SyncKind.FOLDER, it.uid, it.uid in folderUidsHere, it.changedAt) }
        val labels = response.labels.filter { !goneHere(SyncKind.LABEL, it.uid, it.uid in labelUidsHere, it.changedAt) }
        val notes = response.notes.filter { !goneHere(SyncKind.NOTE, it.uid, it.uid in localNotes, it.changedAt) }
        if (folders.isEmpty() && labels.isEmpty() && notes.isEmpty()) return@withTransaction

        val folderIdsHere = localFolders.associate { it.id to it.uid }
        val remoteFolderUids = folders.map { it.uid }.toSet()
        val known = folderUidsHere + remoteFolderUids
        // A folder this response doesn't name keeps the note where it is here, rather than moving it to the default.
        val placed = notes.map { n ->
            if (n.folderUid in known) n else n.copy(folderUid = localNotes[n.uid]?.let { folderIdsHere[it.folderId] } ?: DEFAULT_FOLDER_UID)
        }
        val usedFolders = placed.map { it.folderUid }.toSet() + DEFAULT_FOLDER_UID
        val usedLabels = placed.flatMap { it.labelUids }.toSet()
        val remoteLabelUids = labels.map { it.uid }.toSet()
        val backup = Backup(
            exportedAt = 0,
            vaultKeyId = null,
            folders = folders.map { BackupFolder(it.uid, it.name) } +
                localFolders.filter { it.uid in usedFolders && it.uid !in remoteFolderUids }.map { BackupFolder(it.uid, it.name) },
            labels = labels.map { BackupLabel(it.uid, it.name) } +
                localLabels.filter { it.uid in usedLabels && it.uid !in remoteLabelUids }.map { BackupLabel(it.uid, it.name) },
            notes = placed.map { n ->
                BackupNote(
                    uid = n.uid,
                    folder = n.folderUid,
                    body = n.body,
                    doc = n.doc,
                    createdAt = n.createdAt,
                    updatedAt = n.updatedAt,
                    changedAt = n.changedAt,
                    pinned = n.pinned,
                    color = n.color,
                    locked = false,
                    deletedAt = n.deletedAt,
                    labels = n.labelUids,
                    priority = n.priority,
                    budget = n.budget,
                )
            },
        )
        val had = synced[SyncKind.NOTE].orEmpty()
        val sending = synced[SyncKind.NOTE_SENDING].orEmpty()
        // One phone's copy is the version the other started from, so only one of them changed the note.
        val oneSided = notes.filter { n ->
            val mine = localNotes[n.uid] ?: return@filter false
            n.changedAt == had[n.uid] || n.changedAt == sending[n.uid] || (mine.changedAt == had[n.uid] && n.uid !in sentNotes)
        }.map { it.uid }.toSet()
        backups.restore(
            backup,
            RestoreMode.MERGE,
            lastSyncAt,
            folderTimes = folders.associate { it.uid to it.changedAt },
            labelTimes = labels.associate { it.uid to it.changedAt },
            keepUids = synced[SyncKind.FOLDER].orEmpty().keys + synced[SyncKind.LABEL].orEmpty().keys + DEFAULT_FOLDER_UID,
            oneSided = oneSided,
        )

        // An app version from before priority notes or budgets stores a note without them, which the server still has.
        // The merge skips the note, since nothing else about it differs. A budget of 0 is never taken this way: taking
        // one off moves changedAt, so a server with 0 at the same version is one that didn't know budgets back then.
        notes.forEach { n ->
            val mine = localNotes[n.uid] ?: return@forEach
            if (n.priority != null && n.priority != mine.priority && n.changedAt == mine.changedAt) dao.takePriority(mine.id, n.priority)
            if (n.budget != null && n.budget > 0 && n.budget != mine.budget && n.changedAt == mine.changedAt) dao.takeBudget(mine.id, n.budget)
        }

        // Only what is on this phone now counts as had: a deleted note a merge skipped must not read as deleted here.
        val foldersNow = backupDao.folders().map { it.uid }.toSet()
        val labelsNow = backupDao.labels().map { it.uid }.toSet()
        val notesNow = backupDao.notes().map { it.uid }.toSet()
        dao.putSynced(
            folders.filter { it.uid in foldersNow }.map { SyncedItem(SyncKind.FOLDER, it.uid, it.changedAt) } +
                labels.filter { it.uid in labelsNow }.map { SyncedItem(SyncKind.LABEL, it.uid, it.changedAt) } +
                notes.filter { it.uid in notesNow }.map { SyncedItem(SyncKind.NOTE, it.uid, it.changedAt) },
        )
    }

    private suspend fun applyDeleted(d: SyncDeleted) {
        when (d.kind) {
            SyncKind.NOTE -> dao.noteByUid(d.uid)?.let { if (!it.locked && it.changedAt <= d.deletedAt) dao.deleteNote(it.id) }
            SyncKind.FOLDER -> dao.folderByUid(d.uid)?.let {
                if (it.id != DEFAULT_FOLDER_ID && it.changedAt <= d.deletedAt) {
                    dao.moveNotesToDefault(it.id)
                    dao.deleteFolder(it.id)
                }
            }
            SyncKind.LABEL -> dao.labelByUid(d.uid)?.let {
                if (it.changedAt <= d.deletedAt) {
                    dao.detachLabel(it.id)
                    dao.deleteLabel(it.id)
                }
            }
            else -> return
        }
        dao.dropSynced(d.kind, d.uid)
    }

    // The server rejects a request with a NUL character anywhere, which would stop every sync after it.
    private fun String.withoutNul(): String = if ('\u0000' in this) replace("\u0000", "") else this

    companion object {
        /** The server takes up to 4 MB a request; staying near half leaves room for slow connections. */
        const val MAX_BATCH_BYTES = 2_000_000
        const val MAX_BATCH_ITEMS = 1000

        /** Bigger than the server accepts in one request, even alone, so it is left on this phone. */
        const val MAX_ITEM_BYTES = 3_900_000

        /**
         * [all] as up to three requests, the most wanted first. The server saves a request whole or not at all, so
         * priority notes can't share one with others that might not fit. Deletions go first to free space.
         */
        fun inPushOrder(all: SyncRequest): List<SyncRequest> {
            val (priority, others) = all.notes.partition { it.priority == true && it.deletedAt == null }
            return listOf(all.copy(notes = emptyList()), SyncRequest(all.since, notes = priority), SyncRequest(all.since, notes = others))
        }

        /**
         * Splits [all] into requests of at most [maxBytes] of JSON and [MAX_BATCH_ITEMS] items. The settings go with
         * the first. An item too big for any request is left out.
         */
        fun batches(all: SyncRequest, maxBytes: Int = MAX_BATCH_BYTES): List<SyncRequest> {
            val empty = SyncRequest(since = 0)
            val envelope = empty.toJson().toByteArray().size + 32
            val items = all.folders.map { it to it.toJson().toString() } +
                all.labels.map { it to it.toJson().toString() } +
                all.notes.map { it to it.toJson().toString() } +
                all.deleted.map { it to it.toJson().toString() }
            val out = mutableListOf<SyncRequest>()
            var current = empty.copy(settings = all.settings)
            var size = envelope + (all.settings?.toJson()?.toString()?.toByteArray()?.size ?: 0)
            for ((item, json) in items) {
                val bytes = json.toByteArray().size + 1
                if (bytes + envelope > MAX_ITEM_BYTES) continue
                if (current.itemCount > 0 && (size + bytes > maxBytes || current.itemCount >= MAX_BATCH_ITEMS)) {
                    out += current
                    current = empty
                    size = envelope
                }
                current = when (item) {
                    is SyncFolder -> current.copy(folders = current.folders + item)
                    is SyncLabel -> current.copy(labels = current.labels + item)
                    is SyncNote -> current.copy(notes = current.notes + item)
                    is SyncDeleted -> current.copy(deleted = current.deleted + item)
                    else -> current
                }
                size += bytes
            }
            if (current.itemCount > 0 || current.settings != null) out += current
            return out
        }
    }
}
