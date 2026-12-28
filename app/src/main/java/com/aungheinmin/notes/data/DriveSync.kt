package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

sealed interface DriveOutcome {
    /**
     * [copyFailed]: the backup is saved, but the readable copy in My Drive couldn't be brought up to date.
     * [lockedSame]: there are locked notes, and Drive already had them as they are. [upToDate]: Drive already had
     * everything, so nothing was uploaded. [fromDrive]: changes other phones had backed up, brought in first.
     */
    data class BackedUp(
        val at: Long,
        val copyFailed: Boolean = false,
        val lockedSame: Boolean = false,
        val upToDate: Boolean = false,
        val fromDrive: RestoreSummary? = null,
    ) : DriveOutcome

    data class LockedBackedUp(val at: Long, val upToDate: Boolean, val fromDrive: RestoreSummary? = null) : DriveOutcome
    data class Restored(val summary: RestoreSummary) : DriveOutcome
    data object NoBackup : DriveOutcome

    /** This phone has locked notes and Drive has no key file yet: a recovery key has to be made first. */
    data object NeedsRecoveryKey : DriveOutcome

    /**
     * Drive's locked notes were sealed by another phone's key pair. Entering its recovery key moves this phone
     * onto that pair; [keyFile] is the file to open with it.
     */
    data class NeedsKeyFromDrive(val keyFile: String) : DriveOutcome

    /** The backup has locked notes, but Drive has no key file that opens them. */
    data object KeyMissing : DriveOutcome

    /** [code] is the new recovery key, to show once. */
    data class RecoveryKeyCreated(val code: String) : DriveOutcome
}

/** Whether there are locked notes, and whether they changed since they were last saved to Drive. */
enum class LockedChanges { NO_LOCKED_NOTES, CHANGED, UNCHANGED }

enum class AdoptResult { DONE, WRONG_KEY, VAULT_CLOSED }

/** [autoPaused]: an automatic backup needs something only the person can do, such as entering the recovery key. */
data class DriveStatus(val lastBackupAt: Long? = null, val lastLockedBackupAt: Long? = null, val autoPaused: Boolean = false)

/**
 * Backs up to and restores from the app's hidden Google Drive folder. Every phone signed in to the same Google
 * account shares one vault key pair, kept in Drive as [VaultKeyFile] behind the recovery key, so locked notes
 * from any of them open on the others.
 */
class DriveSync(
    private val backups: Backups,
    private val vault: Vault?,
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
    private val mirror: DriveMirror = DriveMirror(),
) {
    constructor(context: Context, backups: Backups, vault: Vault?) :
        this(backups, vault, context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    val lastBackupAt: Long? get() = prefs.getLong(KEY_LAST_BACKUP, 0).takeIf { it > 0 }

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<DriveStatus> = _status.asStateFlow()

    // Automatic and manual backups can overlap, and each reads Drive, merges, then writes it.
    private val busy = Mutex()

    /** When the locked notes were last uploaded, on their own or with everything else. */
    val lastLockedBackupAt: Long? get() = prefs.getLong(KEY_LAST_LOCKED, 0).takeIf { it > 0 }

    private val savedLocked = MutableStateFlow(prefs.getString(KEY_LOCKED_PRINT, null))

    val lockedChanges: Flow<LockedChanges> = combine(backups.lockedFingerprint(), savedLocked) { now, saved ->
        when (now) {
            null -> LockedChanges.NO_LOCKED_NOTES
            saved -> LockedChanges.UNCHANGED
            else -> LockedChanges.CHANGED
        }
    }

    private val lastSyncAt: Long get() = prefs.getLong(KEY_LAST_SYNC, 0)

    private val timesLock = Any()
    private var timesOwner = 0

    /** Drops the backup and sync times, which only mean something for the Google account they came from. */
    fun forgetAccount() = synchronized(timesLock) {
        timesOwner++
        val seen = readSeen().notes
        if (seen.isNotEmpty()) prefs.edit().putString(KEY_KNOWN, JSONObject(readKnown() + seen).toString()).apply()
        // A reset key file still waiting to upload is kept: it belongs to this phone's keys, not to the account.
        prefs.edit().remove(KEY_LAST_BACKUP).remove(KEY_LAST_SYNC).remove(KEY_LAST_LOCKED).remove(KEY_LOCKED_PRINT)
            .remove(KEY_SEEN).remove(KEY_AUTO_PAUSED).apply()
        savedLocked.value = null
        _status.value = DriveStatus()
    }

    fun pauseAuto() = synchronized(timesLock) {
        prefs.edit().putBoolean(KEY_AUTO_PAUSED, true).apply()
        _status.value = readStatus()
    }

    private fun readStatus() = DriveStatus(lastBackupAt, lastLockedBackupAt, prefs.getBoolean(KEY_AUTO_PAUSED, false))

    /** Saves nothing if the account was forgotten since [owner] was read, so a late finish can't bring its times back. */
    private fun saveTimes(owner: Int, edit: SharedPreferences.Editor.() -> Unit) = synchronized(timesLock) {
        if (owner == timesOwner) {
            prefs.edit().apply(edit).apply()
            savedLocked.value = prefs.getString(KEY_LOCKED_PRINT, null)
            _status.value = readStatus()
        }
    }

    private fun currentOwner(): Int = synchronized(timesLock) { timesOwner }

    /**
     * Uploads only what Drive doesn't already have. With [tree], the readable copy in My Drive is brought up to date
     * too; see [DriveMirror].
     */
    suspend fun backUp(drive: DriveFiles, tree: DriveTree? = null): DriveOutcome {
        busy.withLock {
            val owner = currentOwner()
            uploadPendingKeyFile(drive)
            needsKey(drive)?.let { return it }
            val fromDrive = mergeFromDrive(drive, Backup.NAME, Backup.LOCKED_NAME)
            val all = backups.snapshot(vault?.keyId)
            val open = all.withoutLocked()
            val locked = all.onlyLocked()

            // A note that was just locked or unlocked moves from one file to the other. It is saved in its new file
            // before it leaves the old one, so stopping at any point never leaves it in neither.
            val lockedSave = saveLocked(drive, locked, open)
            val openUploaded = savePart(drive, open, Backup.NAME)
            if (lockedSave.keptUnlocked) savePart(drive, locked, Backup.LOCKED_NAME)
            drive.deleteNamed(Backup.PREVIOUS_NAME)

            val lockedUploaded = lockedSave.uploaded || lockedSave.keptUnlocked
            saveTimes(owner) {
                putLong(KEY_LAST_BACKUP, all.exportedAt)
                putLong(KEY_LAST_SYNC, all.exportedAt)
                putLocked(locked, lockedUploaded)
                putSeen(all, replace = true)
                remove(KEY_AUTO_PAUSED)
            }
            var copyChanged = false
            val copyFailed = tree != null && try {
                copyChanged = mirror.sync(all, drive, tree)
                false
            } catch (e: IOException) {
                true
            }
            return DriveOutcome.BackedUp(
                at = all.exportedAt,
                copyFailed = copyFailed,
                lockedSame = locked.notes.isNotEmpty() && !lockedUploaded,
                upToDate = fromDrive == null && !openUploaded && !lockedUploaded && !copyChanged && !copyFailed,
                fromDrive = fromDrive,
            )
        }
    }

    /**
     * Saves the locked notes and leaves the other notes in Drive alone. Copies from before a note was locked are
     * taken out of the main file and My Drive, so it doesn't stay readable there. The sync time stays as it was,
     * since the other notes weren't synced.
     */
    suspend fun backUpLocked(drive: DriveFiles, tree: DriveTree? = null): DriveOutcome {
        busy.withLock {
            val owner = currentOwner()
            uploadPendingKeyFile(drive)
            needsKey(drive)?.let { return it }
            val fromDrive = mergeFromDrive(drive, Backup.LOCKED_NAME)
            val all = backups.snapshot(vault?.keyId)
            val locked = all.onlyLocked()
            val uploaded = saveLocked(drive, locked, all.withoutLocked()).uploaded
            val lockedUids = locked.notes.map { it.uid }.toSet()
            val main = readPart(drive, Backup.NAME)
            val inMain = main != null && main.notes.any { it.uid in lockedUids }
            if (main != null && inMain) {
                val rest = main.notes.filter { it.uid !in lockedUids }
                val cleaned = main.copy(vaultKeyId = main.vaultKeyId.takeIf { rest.any { it.locked } }, notes = rest)
                drive.replace(Backup.NAME, cleaned.encode(), "application/gzip")
            }
            drive.deleteNamed(Backup.PREVIOUS_NAME)
            val inMyDrive = tree != null && mirror.removeLocked(lockedUids, drive, tree)
            saveTimes(owner) {
                putLocked(locked, uploaded)
                putSeen(locked, replace = false)
            }
            return DriveOutcome.LockedBackedUp(
                all.exportedAt,
                upToDate = fromDrive == null && !uploaded && !inMain && !inMyDrive,
                fromDrive = fromDrive,
            )
        }
    }

    /** What has to happen about the recovery key before this phone's locked notes can go to Drive, if anything. */
    private suspend fun needsKey(drive: DriveFiles): DriveOutcome? {
        val v = vault ?: return null
        if (!backups.hasLockedNotes()) return null
        val remote = readKeyFile(drive)
        if (v.exists) {
            if (remote == null) return DriveOutcome.NeedsRecoveryKey
            return if (VaultKeyFile.parse(remote).keyId != v.keyId) DriveOutcome.NeedsKeyFromDrive(remote) else null
        }
        // Locked notes with no vault came from a phone backup; Drive's key is the likely way to open them.
        return remote?.let { DriveOutcome.NeedsKeyFromDrive(it) }
    }

    /**
     * Brings in what other phones saved to the Drive files [names] since this phone last synced, so its backup
     * doesn't drop their changes. A note this phone has already seen at the same version is left out, so its own
     * uploads don't count as changes and the notes, folders and labels it deleted for good don't come back. Locked
     * notes are only taken when they are sealed for this phone's key pair. Null when nothing changed here.
     */
    private suspend fun mergeFromDrive(drive: DriveFiles, vararg names: String): RestoreSummary? {
        val keyId = vault?.keyId
        val remote = names.mapNotNull { readPart(drive, it) }
            .map { part ->
                if (keyId != null && part.vaultKeyId == keyId) part else part.copy(notes = part.notes.filter { !it.locked })
            }
            .reduceOrNull { a, b -> a.joinedWith(b) } ?: return null
        val seen = readSeen()
        val here = backups.snapshot(keyId)
        val folders = here.folders.map { it.uid }.toSet()
        val labels = here.labels.map { it.uid }.toSet()
        val fresh = remote.copy(
            folders = remote.folders.filter { it.uid in folders || it.uid !in seen.folders },
            labels = remote.labels.filter { it.uid in labels || it.uid !in seen.labels },
            notes = remote.notes.filter { seen.notes[it.uid] != it.changedAt },
        )
        val newFolders = fresh.folders.any { it.uid !in folders }
        val newLabels = fresh.labels.any { it.uid !in labels }
        if (fresh.notes.isEmpty() && !newFolders && !newLabels) return null
        val summary = backups.restore(fresh, RestoreMode.MERGE, lastSyncAt, oneSided = knownIn(fresh))
        val changed = summary.added + summary.updated + summary.conflicts > 0
        return summary.takeIf { changed || newFolders || newLabels }
    }

    /**
     * The versions of notes this phone shared with Drive before signing out. Unlike [Seen], it says nothing about
     * what the account's Drive has, only that such a version isn't another phone's edit.
     */
    private fun readKnown(): Map<String, Long> = try {
        val o = JSONObject(prefs.getString(KEY_KNOWN, null) ?: "{}")
        o.keys().asSequence().associateWith { o.getLong(it) }
    } catch (e: JSONException) {
        emptyMap()
    }

    private fun knownIn(remote: Backup): Set<String> {
        val known = readKnown()
        return remote.notes.filter { known[it.uid] == it.changedAt }.map { it.uid }.toSet()
    }

    private class Seen(val notes: Map<String, Long>, val folders: Set<String>, val labels: Set<String>)

    private fun readSeen(): Seen {
        val o = try {
            JSONObject(prefs.getString(KEY_SEEN, null) ?: return Seen(emptyMap(), emptySet(), emptySet()))
        } catch (e: JSONException) {
            return Seen(emptyMap(), emptySet(), emptySet())
        }
        val notes = o.optJSONObject("notes") ?: JSONObject()
        return Seen(
            notes = notes.keys().asSequence().associateWith { notes.getLong(it) },
            folders = o.optJSONArray("folders").strings(),
            labels = o.optJSONArray("labels").strings(),
        )
    }

    private fun JSONArray?.strings(): Set<String> = if (this == null) emptySet() else (0 until length()).map { getString(it) }.toSet()

    /** Records [backup] as seen in Drive; with [replace], it is everything this phone and Drive now have in common. */
    private fun SharedPreferences.Editor.putSeen(backup: Backup, replace: Boolean) {
        val old = if (replace) Seen(emptyMap(), emptySet(), emptySet()) else readSeen()
        val notes = JSONObject()
        old.notes.forEach { (uid, at) -> notes.put(uid, at) }
        backup.notes.forEach { notes.put(it.uid, it.changedAt) }
        val o = JSONObject()
            .put("notes", notes)
            .put("folders", JSONArray(old.folders + backup.folders.map { it.uid }))
            .put("labels", JSONArray(old.labels + backup.labels.map { it.uid }))
        putString(KEY_SEEN, o.toString())
    }

    private class LockedSave(val uploaded: Boolean, val keptUnlocked: Boolean)

    /**
     * Notes in Drive's locked file that are unlocked here ([open]) stay in it, as the main file may not have them yet.
     */
    private suspend fun saveLocked(drive: DriveFiles, locked: Backup, open: Backup): LockedSave {
        val remote = readPart(drive, Backup.LOCKED_NAME)
        val ours = remote?.takeIf { it.vaultKeyId != null && it.vaultKeyId == vault?.keyId }
        if (locked.notes.isEmpty() && ours == null) {
            // Another phone's locked notes aren't this one's to delete, unless they are sealed for a key pair that
            // was since reset: Drive's key file is then this phone's, and nothing should stay open to the old key.
            val orphaned = remote != null && vault?.keyId != null &&
                readKeyFile(drive)?.let { VaultKeyFile.parse(it).keyId } == vault?.keyId
            if (orphaned) drive.deleteNamed(Backup.LOCKED_NAME)
            return LockedSave(uploaded = orphaned, keptUnlocked = false)
        }
        val openUids = open.notes.map { it.uid }.toSet()
        val kept = ours?.keepNotes { it.uid in openUids }?.takeIf { it.notes.isNotEmpty() }
        val part = if (kept == null) locked else locked.joinedWith(kept)
        val uploaded = savePart(drive, part, Backup.LOCKED_NAME, remote)
        return LockedSave(uploaded, keptUnlocked = kept != null)
    }

    /**
     * Returns false, uploading nothing, when Drive's copy already has the same content. A locked file with no notes
     * left is deleted instead.
     */
    private suspend fun savePart(drive: DriveFiles, part: Backup, name: String, remote: Backup? = null): Boolean {
        val current = remote ?: readPart(drive, name)
        if (current != null && current.hasSameContent(part)) {
            drive.deleteOlder(name)
            return false
        }
        // A note locked since the last backup must not stay readable in an older copy or file version.
        if (name == Backup.LOCKED_NAME && part.notes.isEmpty()) {
            drive.deleteNamed(name)
        } else {
            drive.replace(name, part.encode(), "application/gzip")
        }
        return true
    }

    /** Null when there is no such file or it can't be read, and either way it should be written again. */
    private suspend fun readPart(drive: DriveFiles, name: String): Backup? = try {
        drive.read(name)?.let(Backup::decode)
    } catch (e: BackupFormatException) {
        null
    }

    private fun SharedPreferences.Editor.putLocked(locked: Backup, uploaded: Boolean) {
        if (locked.notes.isEmpty()) {
            remove(KEY_LOCKED_PRINT)
            remove(KEY_LAST_LOCKED)
            return
        }
        putString(KEY_LOCKED_PRINT, locked.fingerprint())
        if (uploaded || lastLockedBackupAt == null) putLong(KEY_LAST_LOCKED, locked.exportedAt)
    }

    suspend fun restore(drive: DriveFiles, mode: RestoreMode): DriveOutcome {
        busy.withLock {
            val owner = currentOwner()
            uploadPendingKeyFile(drive)
            val main = drive.read(Backup.NAME)?.let(Backup::decode)
            val locked = drive.read(Backup.LOCKED_NAME)?.let(Backup::decode)
            val backup = if (main != null && locked != null) main.joinedWith(locked) else main ?: locked ?: return DriveOutcome.NoBackup
            val needed = backup.vaultKeyId
            if (backup.hasLockedNotes && needed != null && needed != vault?.keyId) {
                val remote = readKeyFile(drive)
                if (remote == null || VaultKeyFile.parse(remote).keyId != needed) return DriveOutcome.KeyMissing
                return DriveOutcome.NeedsKeyFromDrive(remote)
            }
            // With only locked notes backed up, replacing would delete every other note on the phone.
            val summary = backups.restore(backup, if (main == null) RestoreMode.MERGE else mode, lastSyncAt, oneSided = knownIn(backup))
            val now = backups.snapshot(vault?.keyId)
            val here = now.onlyLocked()
            val nowAt = now.notes.associate { it.uid to it.changedAt }
            saveTimes(owner) {
                if (main != null) putLong(KEY_LAST_SYNC, clock())
                putSeen(backup.copy(notes = backup.notes.filter { nowAt[it.uid] == it.changedAt }), replace = false)
                if (locked != null && here.notes.isNotEmpty() && here.hasSameContent(locked)) {
                    putString(KEY_LOCKED_PRINT, here.fingerprint())
                }
            }
            return DriveOutcome.Restored(summary)
        }
    }

    /**
     * Makes a new recovery key and puts the key file in Drive, replacing any earlier one for this same key pair
     * (the old recovery key stops working). Gives [DriveOutcome.NeedsKeyFromDrive] instead when Drive already
     * holds another phone's key pair, which must never be overwritten.
     */
    suspend fun createRecoveryKey(drive: DriveFiles, keys: VaultKeys): DriveOutcome {
        busy.withLock {
            val v = checkNotNull(vault)
            uploadPendingKeyFile(drive)
            val remote = readKeyFile(drive)
            if (remote != null && VaultKeyFile.parse(remote).keyId != v.keyId) return DriveOutcome.NeedsKeyFromDrive(remote)
            val code = RecoveryKey.generate()
            // Replaced rather than rewritten, so no older version opens with the old recovery key.
            drive.replace(VaultKeyFile.NAME, v.exportKey(keys, code).toByteArray(), "application/json")
            return DriveOutcome.RecoveryKeyCreated(code)
        }
    }

    /**
     * Replaces the key pair and the unlock key with new ones and makes a new recovery key, for when the old recovery
     * key may be known to someone else. Every locked note here is sealed again under a new note key for the new pair,
     * the key file in Drive is replaced,
     * and other phones ask for the new recovery key on their next backup or restore. The next backup replaces
     * Drive's backup, which until then is still sealed for the old pair. Gives [DriveOutcome.NeedsKeyFromDrive]
     * instead when Drive holds another phone's pair.
     */
    suspend fun resetKey(drive: DriveFiles, keys: VaultKeys): DriveOutcome {
        busy.withLock {
            val v = checkNotNull(vault)
            uploadPendingKeyFile(drive)
            val remote = readKeyFile(drive)
            if (remote != null && VaultKeyFile.parse(remote).keyId != v.keyId) return DriveOutcome.NeedsKeyFromDrive(remote)
            val rotation = v.prepareRotate(keys)
            val code = RecoveryKey.generate()
            val file = VaultKeyFile.create(rotation.publicKey, rotation.newPrivate.encoded, code)
            withContext(NonCancellable) {
                v.commitRotate(rotation)
                // Until it reaches Drive, Drive's key file is the old pair, which would move this phone straight back.
                prefs.edit().putString(KEY_PENDING_KEY_FILE, file).commit()
                backups.rekey(rotation::rekey)
                v.finishRotate()
            }
            try {
                uploadPendingKeyFile(drive)
            } catch (e: IOException) {
                // The recovery key must still be shown; the file goes up with the next backup.
            }
            return DriveOutcome.RecoveryKeyCreated(code)
        }
    }

    private suspend fun uploadPendingKeyFile(drive: DriveFiles) {
        val file = prefs.getString(KEY_PENDING_KEY_FILE, null) ?: return
        drive.replace(VaultKeyFile.NAME, file.toByteArray(), "application/json")
        prefs.edit().remove(KEY_PENDING_KEY_FILE).commit()
    }

    /**
     * Moves this phone onto the key pair in [keyFile]. [keys] is this phone's open vault, needed when it has one so
     * its own locked notes can be sealed again for the new pair.
     */
    suspend fun adopt(keyFile: String, recoveryKey: String, keys: VaultKeys?): AdoptResult {
        busy.withLock {
            val v = checkNotNull(vault)
            if (v.exists && keys == null) return AdoptResult.VAULT_CLOSED
            val adoption = v.prepareAdopt(keyFile, recoveryKey, keys) ?: return AdoptResult.WRONG_KEY
            // Stopping between the two steps would leave notes sealed for a pair this phone doesn't hold yet.
            withContext(NonCancellable) {
                backups.reseal(adoption::reseal)
                v.commitAdopt(adoption)
            }
            return AdoptResult.DONE
        }
    }

    /** An old-format key file reads as none, so the next backup makes a new recovery key in its place. */
    private suspend fun readKeyFile(drive: DriveFiles): String? =
        drive.read(VaultKeyFile.NAME)?.let { String(it) }?.takeIf { VaultKeyFile.isCurrent(it) }

    companion object {
        const val PREFS = "drive"
        private const val KEY_LAST_BACKUP = "last_backup"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_LOCKED = "last_locked_backup"
        private const val KEY_LOCKED_PRINT = "locked_fingerprint"
        private const val KEY_PENDING_KEY_FILE = "pending_key_file"
        private const val KEY_SEEN = "seen"
        private const val KEY_KNOWN = "known"
        private const val KEY_AUTO_PAUSED = "auto_paused"
    }
}
