package com.aungheinmin.notes.ui

import androidx.annotation.StringRes
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.AccountState
import com.aungheinmin.notes.data.AdoptResult
import com.aungheinmin.notes.data.BackupFormatException
import com.aungheinmin.notes.data.DriveException
import com.aungheinmin.notes.data.DriveClient
import com.aungheinmin.notes.data.DriveOutcome
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.HttpDriveFiles
import com.aungheinmin.notes.data.LockedChanges
import com.aungheinmin.notes.data.RecoveryKey
import com.aungheinmin.notes.data.RestoreMode
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.VaultKeyFileException
import com.aungheinmin.notes.data.VaultKeys
import com.aungheinmin.notes.data.driveEmail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface DrivePrompt {
    data object ChooseRestore : DrivePrompt
    data object ConfirmReplace : DrivePrompt
    data object ExplainRecoveryKey : DrivePrompt
    data object ConfirmNewRecoveryKey : DrivePrompt
    data object ConfirmResetKey : DrivePrompt
    data class ShowRecoveryKey(val code: String) : DrivePrompt
    data class EnterRecoveryKey(val wrong: Boolean = false) : DrivePrompt
}

data class DriveMessage(@StringRes val text: Int, val args: List<Any> = emptyList())

data class DriveUiState(
    val busy: Boolean = false,
    val prompt: DrivePrompt? = null,
    val message: DriveMessage? = null,
    /** The work under way is for the locked notes only, so that row shows it. */
    val busyWithLocked: Boolean = false,
    val lastBackupAt: Long? = null,
    val lastLockedBackupAt: Long? = null,
    /** Automatic backups stopped until a backup from Settings goes through. */
    val autoPaused: Boolean = false,
    /** A key pair was just taken from Drive onto a phone with no PIN; Settings should offer to set one. */
    val needsPin: Boolean = false,
)

/**
 * The Google Drive rows in Settings, held by the app so a backup carries on, and its prompts come back, after
 * the PIN screen has covered Settings. It does nothing unless [account] is signed in, and signing out stops any
 * work and forgets everything kept for that account.
 */
class DriveBackupController(
    private val sync: DriveSync,
    private val vault: Vault,
    private val account: StateFlow<AccountState>,
    private val scope: CoroutineScope,
    private val files: (String) -> DriveClient = ::HttpDriveFiles,
) {
    private val _state = MutableStateFlow(
        sync.status.value.let { DriveUiState(lastBackupAt = it.lastBackupAt, lastLockedBackupAt = it.lastLockedBackupAt, autoPaused = it.autoPaused) },
    )
    val state: StateFlow<DriveUiState> = _state.asStateFlow()

    val lockedChanges: Flow<LockedChanges> = sync.lockedChanges.distinctUntilChanged().flowOn(Dispatchers.Default)

    private sealed interface Task {
        data object BackUp : Task
        data object BackUpLocked : Task
        data class Restore(val mode: RestoreMode) : Task
    }

    // A Drive access token lasts about an hour, longer than any one of these flows.
    private var token: String? = null
    private var task: Task? = null
    private var keyFile: String? = null

    private val lock = Any()
    private var session = 0
    private var job: Job? = null

    private val signedIn: Boolean get() = account.value.driveEmail != null

    init {
        // Also runs at startup, which covers a session that expired while the app was closed.
        scope.launch { account.collect { if (it.driveEmail == null) forgetAccount() } }
        // Automatic backups change these too, while Settings may be open.
        scope.launch {
            sync.status.collect { s ->
                _state.update {
                    it.copy(lastBackupAt = s.lastBackupAt, lastLockedBackupAt = s.lastLockedBackupAt, autoPaused = s.autoPaused)
                }
            }
        }
    }

    private fun forgetAccount() = synchronized(lock) {
        session++
        job?.cancel()
        job = null
        token = null
        task = null
        keyFile = null
        sync.forgetAccount()
        _state.update { DriveUiState(needsPin = it.needsPin) }
    }

    fun setToken(token: String) {
        if (signedIn) this.token = token
    }

    fun backUp(token: String) {
        if (!signedIn) return
        setToken(token)
        run(Task.BackUp)
    }

    fun backUpLocked(token: String) {
        if (!signedIn) return
        setToken(token)
        run(Task.BackUpLocked)
    }

    private fun run(t: Task) {
        task = t
        when (t) {
            Task.BackUp -> runDrive { sync.backUp(it, it) }
            Task.BackUpLocked -> runDrive { sync.backUpLocked(it, it) }
            is Task.Restore -> runDrive { sync.restore(it, t.mode) }
        }
    }

    fun chooseRestore() = prompt(DrivePrompt.ChooseRestore)

    fun confirmReplace() = prompt(DrivePrompt.ConfirmReplace)

    fun restore(token: String, mode: RestoreMode) {
        if (!signedIn) return
        setToken(token)
        run(Task.Restore(mode))
    }

    fun confirmNewRecoveryKey() = prompt(DrivePrompt.ConfirmNewRecoveryKey)

    /** [keys] are taken while the PIN screen still has the vault open; null if it didn't open. */
    fun createRecoveryKey(keys: VaultKeys?) {
        if (!signedIn) return
        if (keys == null) return fail(R.string.drive_vault_closed)
        runDrive { sync.createRecoveryKey(it, keys) }
    }

    fun confirmResetKey() = prompt(DrivePrompt.ConfirmResetKey)

    /** Backs up straight after the new recovery key is saved, so Drive's backup is sealed for the new pair too. */
    fun resetKey(keys: VaultKeys?) {
        if (!signedIn) return
        if (keys == null) return fail(R.string.drive_vault_closed)
        task = Task.BackUp
        runDrive { sync.resetKey(it, keys) }
    }

    fun recoveryKeySaved() {
        if (!signedIn) return
        prompt(null)
        val t = task
        if (t == null) message(R.string.drive_new_recovery_key_made) else run(t)
    }

    /** False when [code] can't be a recovery key, so no PIN is asked for before saying so. */
    fun checkRecoveryKey(code: String): Boolean {
        if (RecoveryKey.normalize(code) != null) return true
        prompt(DrivePrompt.EnterRecoveryKey(wrong = true))
        return false
    }

    fun adopt(code: String, keys: VaultKeys?) {
        val file = keyFile ?: return
        start {
            val result = try {
                sync.adopt(file, code, keys)
            } catch (e: VaultKeyFileException) {
                return@start { fail(R.string.drive_key_damaged) }
            }
            // The vault has changed by now, so the PIN is offered even if the account was signed out meanwhile.
            if (result == AdoptResult.DONE) _state.update { it.copy(needsPin = !vault.hasPin.value) }
            return@start { adopted(result) }
        }
    }

    private fun adopted(result: AdoptResult) {
        when (result) {
            AdoptResult.WRONG_KEY -> prompt(DrivePrompt.EnterRecoveryKey(wrong = true))
            AdoptResult.VAULT_CLOSED -> fail(R.string.drive_vault_closed)
            AdoptResult.DONE -> {
                keyFile = null
                val t = task
                if (t == null) message(R.string.drive_key_adopted) else run(t)
            }
        }
    }

    /** Hides the prompt while the PIN screen asks for the vault, keeping what to carry on with. */
    fun hidePrompt() = prompt(null)

    fun dismissPrompt() {
        task = null
        keyFile = null
        prompt(null)
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun pinOffered() = _state.update { it.copy(needsPin = false) }

    private fun runDrive(block: suspend (DriveClient) -> DriveOutcome) {
        val t = token ?: return
        start {
            val outcome = try {
                block(files(t))
            } catch (e: DriveException) {
                if (e.status != 401 && e.status != 403) return@start { fail(R.string.drive_offline) }
                return@start {
                    token = null
                    fail(R.string.drive_access_failed)
                }
            } catch (e: IOException) {
                return@start { fail(R.string.drive_offline) }
            } catch (e: BackupFormatException) {
                return@start { fail(R.string.drive_unreadable) }
            } catch (e: VaultKeyFileException) {
                return@start { fail(R.string.drive_unreadable) }
            }
            return@start { handle(outcome) }
        }
    }

    /** Runs [work] in the background, then what it returns, unless the account was signed out in between. */
    private fun start(work: suspend () -> (() -> Unit)) {
        synchronized(lock) {
            if (!signedIn) return
            val started = session
            _state.update { it.copy(busy = true, busyWithLocked = task == Task.BackUpLocked, prompt = null) }
            job = scope.launch(Dispatchers.Default) {
                var finish: () -> Unit = {}
                try {
                    finish = work()
                } finally {
                    synchronized(lock) {
                        if (session == started) {
                            _state.update { it.copy(busy = false) }
                            finish()
                        }
                    }
                }
            }
        }
    }

    private fun handle(outcome: DriveOutcome) {
        when (outcome) {
            is DriveOutcome.BackedUp -> {
                task = null
                val merged = outcome.fromDrive
                when {
                    outcome.copyFailed -> message(R.string.drive_backed_up_copy_failed)
                    merged != null && merged.conflicts > 0 ->
                        message(R.string.drive_backed_up_merged_conflicts, merged.added, merged.updated, merged.conflicts)
                    merged != null -> message(R.string.drive_backed_up_merged, merged.added, merged.updated)
                    outcome.upToDate -> message(R.string.drive_up_to_date)
                    outcome.lockedSame -> message(R.string.drive_backed_up_locked_same)
                    else -> message(R.string.drive_backed_up)
                }
            }
            is DriveOutcome.LockedBackedUp -> {
                task = null
                message(if (outcome.upToDate) R.string.drive_up_to_date else R.string.drive_locked_backed_up)
            }
            is DriveOutcome.Restored -> {
                task = null
                val s = outcome.summary
                message(
                    if (s.conflicts > 0) R.string.drive_restored_conflicts else R.string.drive_restored,
                    s.added, s.updated, s.conflicts,
                )
            }
            DriveOutcome.NoBackup -> fail(R.string.drive_no_backup)
            DriveOutcome.KeyMissing -> fail(R.string.drive_key_missing)
            DriveOutcome.NeedsRecoveryKey -> prompt(DrivePrompt.ExplainRecoveryKey)
            is DriveOutcome.NeedsKeyFromDrive -> {
                keyFile = outcome.keyFile
                prompt(DrivePrompt.EnterRecoveryKey())
            }
            is DriveOutcome.RecoveryKeyCreated -> prompt(DrivePrompt.ShowRecoveryKey(outcome.code))
        }
    }

    private fun prompt(prompt: DrivePrompt?) {
        if (prompt == null || signedIn) _state.update { it.copy(prompt = prompt) }
    }

    private fun message(@StringRes text: Int, vararg args: Any) =
        _state.update { it.copy(message = DriveMessage(text, args.toList())) }

    private fun fail(@StringRes text: Int) {
        task = null
        keyFile = null
        _state.update { it.copy(prompt = null, message = DriveMessage(text)) }
    }
}
