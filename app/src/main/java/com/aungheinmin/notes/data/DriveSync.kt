package com.aungheinmin.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface DriveOutcome {
    /** [copyFailed]: the backup is saved, but the readable copy in My Drive couldn't be brought up to date. */
    data class BackedUp(val at: Long, val copyFailed: Boolean = false) : DriveOutcome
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

    private val lastSyncAt: Long get() = prefs.getLong(KEY_LAST_SYNC, 0)

    private val timesLock = Any()
    private var timesOwner = 0

    /** Drops the backup and sync times, which only mean something for the Google account they came from. */
    fun forgetAccount() = synchronized(timesLock) {
        timesOwner++
        prefs.edit().clear().apply()
    }

    /** Saves nothing if the account was forgotten since [owner] was read, so a late finish can't bring its times back. */
    private fun saveTimes(owner: Int, edit: SharedPreferences.Editor.() -> Unit) = synchronized(timesLock) {
        if (owner == timesOwner) prefs.edit().apply(edit).apply()
    }

    private fun currentOwner(): Int = synchronized(timesLock) { timesOwner }

    /** With [tree], the readable copy in My Drive is brought up to date too; see [DriveMirror]. */
    suspend fun backUp(drive: DriveFiles, tree: DriveTree? = null): DriveOutcome {
        val owner = currentOwner()
        val v = vault
        var keyId: String? = null
        if (v != null && backups.hasLockedNotes()) {
            val remote = readKeyFile(drive)
            if (v.exists) {
                if (remote == null) return DriveOutcome.NeedsRecoveryKey
                if (VaultKeyFile.parse(remote).keyId != v.keyId) return DriveOutcome.NeedsKeyFromDrive(remote)
                keyId = v.keyId
            } else if (remote != null) {
                // Locked notes with no vault came from a phone backup; Drive's key is the likely way to open them.
                return DriveOutcome.NeedsKeyFromDrive(remote)
            }
        }
        val backup = backups.snapshot(keyId)
        // A note locked since the last backup must not stay readable in an older copy or file version.
        drive.replace(Backup.NAME, backup.encode(), "application/gzip")
        drive.deleteNamed(Backup.PREVIOUS_NAME)
        saveTimes(owner) {
            putLong(KEY_LAST_BACKUP, backup.exportedAt)
            putLong(KEY_LAST_SYNC, backup.exportedAt)
        }
        val copyFailed = tree != null && try {
            mirror.sync(backup, drive, tree)
            false
        } catch (e: IOException) {
            true
        }
        return DriveOutcome.BackedUp(backup.exportedAt, copyFailed)
    }

    suspend fun restore(drive: DriveFiles, mode: RestoreMode): DriveOutcome {
        val owner = currentOwner()
        val bytes = drive.read(Backup.NAME) ?: return DriveOutcome.NoBackup
        val backup = Backup.decode(bytes)
        val needed = backup.vaultKeyId
        if (backup.hasLockedNotes && needed != null && needed != vault?.keyId) {
            val remote = readKeyFile(drive)
            if (remote == null || VaultKeyFile.parse(remote).keyId != needed) return DriveOutcome.KeyMissing
            return DriveOutcome.NeedsKeyFromDrive(remote)
        }
        val summary = backups.restore(backup, mode, lastSyncAt)
        saveTimes(owner) { putLong(KEY_LAST_SYNC, clock()) }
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
        // Replaced rather than rewritten, so no older version opens with the old recovery key.
        drive.replace(VaultKeyFile.NAME, v.exportKey(keys, code).toByteArray(), "application/json")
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

    /** An old-format key file reads as none, so the next backup makes a new recovery key in its place. */
    private suspend fun readKeyFile(drive: DriveFiles): String? =
        drive.read(VaultKeyFile.NAME)?.let { String(it) }?.takeIf { VaultKeyFile.isCurrent(it) }

    companion object {
        const val PREFS = "drive"
        private const val KEY_LAST_BACKUP = "last_backup"
        private const val KEY_LAST_SYNC = "last_sync"
    }
}
