package com.aungheinmin.notes.ui

import androidx.annotation.StringRes
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.AdoptResult
import com.aungheinmin.notes.data.BackupFormatException
import com.aungheinmin.notes.data.DriveException
import com.aungheinmin.notes.data.DriveClient
import com.aungheinmin.notes.data.DriveOutcome
import com.aungheinmin.notes.data.DriveSync
import com.aungheinmin.notes.data.HttpDriveFiles
import com.aungheinmin.notes.data.RecoveryKey
import com.aungheinmin.notes.data.RestoreMode
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.VaultKeyFileException
import com.aungheinmin.notes.data.VaultKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface DrivePrompt {
    data object ChooseRestore : DrivePrompt
    data object ConfirmReplace : DrivePrompt
    data object ExplainRecoveryKey : DrivePrompt
    data object ConfirmNewRecoveryKey : DrivePrompt
    data class ShowRecoveryKey(val code: String) : DrivePrompt
    data class EnterRecoveryKey(val wrong: Boolean = false) : DrivePrompt
}

data class DriveMessage(@StringRes val text: Int, val args: List<Any> = emptyList())

data class DriveUiState(
    val busy: Boolean = false,
    val prompt: DrivePrompt? = null,
    val message: DriveMessage? = null,
    val lastBackupAt: Long? = null,
    /** A key pair was just taken from Drive onto a phone with no PIN; Settings should offer to set one. */
    val needsPin: Boolean = false,
)

/**
 * The Google Drive rows in Settings, held by the app so a backup carries on, and its prompts come back, after
 * the PIN screen has covered Settings.
 */
class DriveBackupController(
    private val sync: DriveSync,
    private val vault: Vault,
    private val scope: CoroutineScope,
    private val files: (String) -> DriveClient = ::HttpDriveFiles,
) {
    private val _state = MutableStateFlow(DriveUiState(lastBackupAt = sync.lastBackupAt))
    val state: StateFlow<DriveUiState> = _state.asStateFlow()

    private sealed interface Task {
        data object BackUp : Task
        data class Restore(val mode: RestoreMode) : Task
    }

    // A Drive access token lasts about an hour, longer than any one of these flows.
    private var token: String? = null
    private var task: Task? = null
    private var keyFile: String? = null

    fun setToken(token: String) {
        this.token = token
    }

    fun backUp(token: String) {
        setToken(token)
        task = Task.BackUp
        runDrive { sync.backUp(it, it) }
    }

    fun chooseRestore() = prompt(DrivePrompt.ChooseRestore)

    fun confirmReplace() = prompt(DrivePrompt.ConfirmReplace)

    fun restore(token: String, mode: RestoreMode) {
        setToken(token)
        task = Task.Restore(mode)
        runDrive { sync.restore(it, mode) }
    }

    fun confirmNewRecoveryKey() = prompt(DrivePrompt.ConfirmNewRecoveryKey)

    /** [keys] are taken while the PIN screen still has the vault open; null if it didn't open. */
    fun createRecoveryKey(keys: VaultKeys?) {
        if (keys == null) return fail(R.string.drive_vault_closed)
        runDrive { sync.createRecoveryKey(it, keys) }
    }

    fun recoveryKeySaved() {
        prompt(null)
        if (task == Task.BackUp) runDrive { sync.backUp(it, it) } else message(R.string.drive_new_recovery_key_made)
    }

    /** False when [code] can't be a recovery key, so no PIN is asked for before saying so. */
    fun checkRecoveryKey(code: String): Boolean {
        if (RecoveryKey.normalize(code) != null) return true
        prompt(DrivePrompt.EnterRecoveryKey(wrong = true))
        return false
    }

    fun adopt(code: String, keys: VaultKeys?) {
        val file = keyFile ?: return
        prompt(null)
        scope.launch(Dispatchers.Default) {
            _state.update { it.copy(busy = true) }
            val result = try {
                sync.adopt(file, code, keys)
            } catch (e: VaultKeyFileException) {
                null
            } finally {
                _state.update { it.copy(busy = false) }
            }
            when (result) {
                null -> fail(R.string.drive_unreadable)
                AdoptResult.WRONG_KEY -> prompt(DrivePrompt.EnterRecoveryKey(wrong = true))
                AdoptResult.VAULT_CLOSED -> fail(R.string.drive_vault_closed)
                AdoptResult.DONE -> {
                    keyFile = null
                    _state.update { it.copy(needsPin = !vault.hasPin.value) }
                    when (val t = task) {
                        Task.BackUp -> runDrive { sync.backUp(it, it) }
                        is Task.Restore -> runDrive { sync.restore(it, t.mode) }
                        null -> message(R.string.drive_key_adopted)
                    }
                }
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
        scope.launch(Dispatchers.Default) {
            _state.update { it.copy(busy = true, prompt = null) }
            val outcome = try {
                block(files(t))
            } catch (e: DriveException) {
                if (e.status == 401 || e.status == 403) token = null
                return@launch fail(if (e.status == 401 || e.status == 403) R.string.drive_access_failed else R.string.drive_offline)
            } catch (e: IOException) {
                return@launch fail(R.string.drive_offline)
            } catch (e: BackupFormatException) {
                return@launch fail(R.string.drive_unreadable)
            } catch (e: VaultKeyFileException) {
                return@launch fail(R.string.drive_unreadable)
            } finally {
                _state.update { it.copy(busy = false) }
            }
            handle(outcome)
        }
    }

    private fun handle(outcome: DriveOutcome) {
        when (outcome) {
            is DriveOutcome.BackedUp -> {
                task = null
                val text = if (outcome.copyFailed) R.string.drive_backed_up_copy_failed else R.string.drive_backed_up
                _state.update { it.copy(lastBackupAt = outcome.at, message = DriveMessage(text)) }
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

    private fun prompt(prompt: DrivePrompt?) = _state.update { it.copy(prompt = prompt) }

    private fun message(@StringRes text: Int, vararg args: Any) =
        _state.update { it.copy(message = DriveMessage(text, args.toList())) }

    private fun fail(@StringRes text: Int) {
        task = null
        keyFile = null
        _state.update { it.copy(prompt = null, message = DriveMessage(text)) }
    }
}
