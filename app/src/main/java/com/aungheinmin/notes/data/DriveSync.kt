package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface DriveOutcome {
    /**
     * [copyFailed]: the backup is saved, but the readable copy in My Drive couldn't be brought up to date.
     * [lockedSame]: there are locked notes, and Drive already had them as they are. [upToDate]: Drive already had
     * everything, so nothing was uploaded.
     */
    data class BackedUp(
        val at: Long,
        val copyFailed: Boolean = false,
        val lockedSame: Boolean = false,
        val upToDate: Boolean = false,
    ) : DriveOutcome

    data class LockedBackedUp(val at: Long, val upToDate: Boolean) : DriveOutcome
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
        prefs.edit().clear().apply()
        savedLocked.value = null
    }

    /** Saves nothing if the account was forgotten since [owner] was read, so a late finish can't bring its times back. */
    private fun saveTimes(owner: Int, edit: SharedPreferences.Editor.() -> Unit) = synchronized(timesLock) {
        if (owner == timesOwner) {
            prefs.edit().apply(edit).apply()
            savedLocked.value = prefs.getString(KEY_LOCKED_PRINT, null)
        }
    }

    private fun currentOwner(): Int = synchronized(timesLock) { timesOwner }

    /**
     * Uploads only what Drive doesn't already have. With [tree], the readable copy in My Drive is brought up to date
     * too; see [DriveMirror].
     */
    suspend fun backUp(drive: DriveFiles, tree: DriveTree? = null): DriveOutcome {
        val owner = currentOwner()
        needsKey(drive)?.let { return it }
        val all = backups.snapshot(vault?.keyId)
        val open = all.withoutLocked()
        val locked = all.onlyLocked()

        // A note that was just locked or unlocked moves from one file to the other. It is saved in its new file
        // before it leaves the old one, so stopping at any point never leaves it in neither.
        val lockedSave = saveLocked(drive, locked, open)
        val openUploaded = savePart(drive, open, Backup.NAME, Backup.PREVIOUS_NAME)
        if (lockedSave.keptUnlocked) savePart(drive, locked, Backup.LOCKED_NAME, Backup.LOCKED_PREVIOUS_NAME)

        val lockedUploaded = lockedSave.uploaded || lockedSave.keptUnlocked
        saveTimes(owner) {
            putLong(KEY_LAST_BACKUP, all.exportedAt)
            putLong(KEY_LAST_SYNC, all.exportedAt)
            putLocked(locked, lockedUploaded)
        }
        var copyChanged = false
        val copyFailed = tree != null && try {
            copyChanged = mirror.sync(open, drive, tree)
            false
        } catch (e: IOException) {
            true
        }
        return DriveOutcome.BackedUp(
            at = all.exportedAt,
            copyFailed = copyFailed,
            lockedSame = locked.notes.isNotEmpty() && !lockedUploaded,
            upToDate = !openUploaded && !lockedUploaded && !copyChanged && !copyFailed,
        )
    }

    /**
     * Saves the locked notes and leaves the rest of the backup alone. The sync time stays as it was, since the other
     * notes weren't synced.
     */
    suspend fun backUpLocked(drive: DriveFiles): DriveOutcome {
        val owner = currentOwner()
        needsKey(drive)?.let { return it }
        val all = backups.snapshot(vault?.keyId)
        val locked = all.onlyLocked()
        val uploaded = saveLocked(drive, locked, all.withoutLocked()).uploaded
        saveTimes(owner) { putLocked(locked, uploaded) }
        return DriveOutcome.LockedBackedUp(all.exportedAt, upToDate = !uploaded)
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

    private class LockedSave(val uploaded: Boolean, val keptUnlocked: Boolean)

    /**
     * Notes in Drive's locked file that are unlocked here ([open]) stay in it, as the main file may not have them yet.
     */
    private suspend fun saveLocked(drive: DriveFiles, locked: Backup, open: Backup): LockedSave {
        val remote = readPart(drive, Backup.LOCKED_NAME)
        val ours = remote?.takeIf { it.vaultKeyId != null && it.vaultKeyId == vault?.keyId }
        // With no locked notes here, a file this phone's key doesn't open is another phone's and not ours to empty.
        if (locked.notes.isEmpty() && ours == null) return LockedSave(uploaded = false, keptUnlocked = false)
        val openUids = open.notes.map { it.uid }.toSet()
        val kept = ours?.keepNotes { it.uid in openUids }?.takeIf { it.notes.isNotEmpty() }
        val part = if (kept == null) locked else locked.joinedWith(kept)
        val uploaded = savePart(drive, part, Backup.LOCKED_NAME, Backup.LOCKED_PREVIOUS_NAME, remote)
        return LockedSave(uploaded, keptUnlocked = kept != null)
    }

    /** Returns false, uploading nothing, when Drive's copy already has the same content. */
    private suspend fun savePart(
        drive: DriveFiles,
        part: Backup,
        name: String,
        previousName: String,
        remote: Backup? = null,
    ): Boolean {
        val current = remote ?: readPart(drive, name)
        if (current != null && current.hasSameContent(part)) return false
        // The last backup is kept one step back, so an upload cut short never leaves nothing to restore.
        drive.rename(name, previousName)
        drive.write(name, part.encode(), "application/gzip")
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
        val owner = currentOwner()
        val main = (drive.read(Backup.NAME) ?: drive.read(Backup.PREVIOUS_NAME))?.let(Backup::decode)
        val locked = (drive.read(Backup.LOCKED_NAME) ?: drive.read(Backup.LOCKED_PREVIOUS_NAME))?.let(Backup::decode)
        val backup = if (main != null && locked != null) main.joinedWith(locked) else main ?: locked ?: return DriveOutcome.NoBackup
        val needed = backup.vaultKeyId
        if (backup.hasLockedNotes && needed != null && needed != vault?.keyId) {
            val remote = readKeyFile(drive)
            if (remote == null || VaultKeyFile.parse(remote).keyId != needed) return DriveOutcome.KeyMissing
            return DriveOutcome.NeedsKeyFromDrive(remote)
        }
        // With only locked notes backed up, replacing would delete every other note on the phone.
        val summary = backups.restore(backup, if (main == null) RestoreMode.MERGE else mode, lastSyncAt)
        val here = backups.snapshot(vault?.keyId).onlyLocked()
        saveTimes(owner) {
            if (main != null) putLong(KEY_LAST_SYNC, clock())
            if (locked != null && here.notes.isNotEmpty() && here.hasSameContent(locked)) {
                putString(KEY_LOCKED_PRINT, here.fingerprint())
            }
        }
        return DriveOutcome.Restored(summary)
    }

    /**
     * Makes a new recovery key and puts the key file in Drive, replacing any earlier one for this same key pair
     * (the old recovery key stops working). Gives [DriveOutcome.NeedsKeyFromDrive] instead when Drive already
     * holds another phone's key pair, which must never be overwritten.
     */
    suspend fun createRecoveryKey(drive: DriveFiles, keys: VaultKeys): DriveOutcome {
        val v = checkNotNull(vault)
        val remote = readKeyFile(drive)
        if (remote != null && VaultKeyFile.parse(remote).keyId != v.keyId) return DriveOutcome.NeedsKeyFromDrive(remote)
        val code = RecoveryKey.generate()
        drive.write(VaultKeyFile.NAME, v.exportKey(keys, code).toByteArray(), "application/json")
        return DriveOutcome.RecoveryKeyCreated(code)
    }

    /**
     * Moves this phone onto the key pair in [keyFile]. [keys] is this phone's open vault, needed when it has one so
     * its own locked notes can be sealed again for the new pair.
     */
    suspend fun adopt(keyFile: String, recoveryKey: String, keys: VaultKeys?): AdoptResult {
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

    private suspend fun readKeyFile(drive: DriveFiles): String? = drive.read(VaultKeyFile.NAME)?.let { String(it) }

    companion object {
        const val PREFS = "drive"
        private const val KEY_LAST_BACKUP = "last_backup"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_LOCKED = "last_locked_backup"
        private const val KEY_LOCKED_PRINT = "locked_fingerprint"
    }
}
