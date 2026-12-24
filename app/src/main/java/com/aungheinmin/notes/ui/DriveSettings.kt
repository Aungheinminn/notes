package com.aungheinmin.notes.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.LockedChanges
import com.aungheinmin.notes.data.RestoreMode
import com.aungheinmin.notes.data.Vault

/** The Google Drive rows in Settings, greyed out unless [signedIn]. [access] gets a Drive token, then runs what it's given. */
@Composable
fun DriveRows(
    state: DriveUiState,
    drive: DriveBackupController,
    vault: Vault,
    signedIn: Boolean,
    access: ((String) -> Unit) -> Unit,
) {
    val busy = state.busy
    val lockedChanges by drive.lockedChanges.collectAsStateWithLifecycle(LockedChanges.NO_LOCKED_NOTES)
    val hasLocked = lockedChanges != LockedChanges.NO_LOCKED_NOTES
    val enabled = signedIn && !busy
    val disabledColor = MaterialTheme.colorScheme.onSurfaceVariant
    val rowColor = if (signedIn) MaterialTheme.colorScheme.onSurface else disabledColor
    val rows = 2 + (if (hasLocked) 1 else 0) + (if (vault.exists) 2 else 0)
    GroupedRow(index = 0, count = rows, onClick = { access { drive.backUp(it) } }, enabled = enabled) {
        val working = busy && !state.busyWithLocked
        Text(
            stringResource(if (working) R.string.drive_working else R.string.drive_back_up),
            style = MaterialTheme.typography.bodyLarge,
            color = if (working) disabledColor else rowColor,
            modifier = Modifier.weight(1f),
        )
        if (working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }
    if (hasLocked) {
        val working = busy && state.busyWithLocked
        val unchanged = signedIn && !working && lockedChanges == LockedChanges.UNCHANGED
        GroupedRow(index = 1, count = rows, onClick = { access { drive.backUpLocked(it) } }, enabled = enabled && !unchanged) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (working) R.string.drive_working else R.string.drive_back_up_locked),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (working || unchanged) disabledColor else rowColor,
                )
                if (unchanged) {
                    Text(
                        stringResource(R.string.drive_locked_no_changes),
                        style = MaterialTheme.typography.bodySmall,
                        color = disabledColor,
                    )
                }
            }
            if (working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
    GroupedRow(index = if (hasLocked) 2 else 1, count = rows, onClick = { drive.chooseRestore() }, enabled = enabled) {
        Text(stringResource(R.string.drive_restore), style = MaterialTheme.typography.bodyLarge, color = rowColor, modifier = Modifier.weight(1f))
        Icon(NotesIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (vault.exists) {
        GroupedRow(index = rows - 2, count = rows, onClick = { drive.confirmNewRecoveryKey() }, enabled = enabled) {
            Text(stringResource(R.string.drive_new_recovery_key), style = MaterialTheme.typography.bodyLarge, color = rowColor, modifier = Modifier.weight(1f))
        }
        GroupedRow(index = rows - 1, count = rows, onClick = { drive.confirmResetKey() }, enabled = enabled) {
            Text(
                stringResource(R.string.drive_reset_key),
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.error else disabledColor,
                modifier = Modifier.weight(1f),
            )
        }
    }
    val last = state.lastBackupAt.takeIf { signedIn }
    val footnote = if (signedIn) null else stringResource(R.string.drive_signed_out_footnote)
    // The same time as the full backup means they went together, which the first line already says.
    val lastLocked = state.lastLockedBackupAt.takeIf { signedIn && it != last }
    val lines = listOfNotNull(
        last?.let { stringResource(R.string.drive_last_backup, lastBackupTime(it)) },
        lastLocked?.let { stringResource(R.string.drive_last_locked_backup, lastBackupTime(it)) },
        footnote,
    )
    if (lines.isEmpty()) return
    Text(
        lines.joinToString("\n"),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp),
    )
}

@Composable
private fun lastBackupTime(at: Long): String {
    val now = System.currentTimeMillis()
    // Android's own wording would read "0 minutes ago" for a backup made moments ago.
    if (now - at < DateUtils.MINUTE_IN_MILLIS) return stringResource(R.string.drive_just_now)
    return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

/**
 * The questions a backup or restore can stop to ask. [openVault] asks for the PIN (or the phone's lock) and runs
 * its argument while the vault is open, so the keys can be taken.
 */
@Composable
fun DriveDialogs(
    state: DriveUiState,
    drive: DriveBackupController,
    vault: Vault,
    access: ((String) -> Unit) -> Unit,
    openVault: (() -> Unit) -> Unit,
) {
    when (val prompt = state.prompt) {
        null -> Unit
        DrivePrompt.ChooseRestore -> AlertDialog(
            onDismissRequest = drive::dismissPrompt,
            title = { Text(stringResource(R.string.restore_title)) },
            text = { Text(stringResource(R.string.restore_message)) },
            confirmButton = {
                TextButton(onClick = {
                    drive.hidePrompt()
                    access { drive.restore(it, RestoreMode.MERGE) }
                }) { Text(stringResource(R.string.restore_merge)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = drive::confirmReplace) {
                        Text(stringResource(R.string.restore_replace), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
        DrivePrompt.ConfirmReplace -> AlertDialog(
            onDismissRequest = drive::dismissPrompt,
            title = { Text(stringResource(R.string.replace_title)) },
            text = { Text(stringResource(R.string.replace_message)) },
            confirmButton = {
                TextButton(onClick = {
                    drive.hidePrompt()
                    access { drive.restore(it, RestoreMode.REPLACE) }
                }) { Text(stringResource(R.string.restore_replace), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) } },
        )
        DrivePrompt.ExplainRecoveryKey -> AlertDialog(
            onDismissRequest = drive::dismissPrompt,
            title = { Text(stringResource(R.string.recovery_key_intro_title)) },
            text = { Text(stringResource(R.string.recovery_key_intro_message)) },
            confirmButton = {
                TextButton(onClick = {
                    drive.hidePrompt()
                    openVault { drive.createRecoveryKey(vault.keys()) }
                }) { Text(stringResource(R.string.drive_continue)) }
            },
            dismissButton = { TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) } },
        )
        DrivePrompt.ConfirmResetKey -> AlertDialog(
            onDismissRequest = drive::dismissPrompt,
            title = { Text(stringResource(R.string.reset_key_title)) },
            text = { Text(stringResource(R.string.reset_key_message)) },
            confirmButton = {
                TextButton(onClick = {
                    drive.dismissPrompt()
                    access { token ->
                        drive.setToken(token)
                        openVault { drive.resetKey(vault.keys()) }
                    }
                }) { Text(stringResource(R.string.reset_key_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) } },
        )
        DrivePrompt.ConfirmNewRecoveryKey -> AlertDialog(
            onDismissRequest = drive::dismissPrompt,
            title = { Text(stringResource(R.string.new_recovery_key_title)) },
            text = { Text(stringResource(R.string.new_recovery_key_message)) },
            confirmButton = {
                TextButton(onClick = {
                    drive.dismissPrompt()
                    access { token ->
                        drive.setToken(token)
                        openVault { drive.createRecoveryKey(vault.keys()) }
                    }
                }) { Text(stringResource(R.string.drive_continue)) }
            },
            dismissButton = { TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) } },
        )
        is DrivePrompt.ShowRecoveryKey -> {
            val context = LocalContext.current
            AlertDialog(
                // Closing by accident would lose the only chance to see the key.
                onDismissRequest = {},
                title = { Text(stringResource(R.string.recovery_key_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.recovery_key_message))
                        SelectionContainer {
                            Text(
                                prompt.code,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        clearSecret(context, prompt.code)
                        drive.recoveryKeySaved()
                    }) { Text(stringResource(R.string.recovery_key_saved)) }
                },
                dismissButton = {
                    TextButton(onClick = { copySecret(context, prompt.code) }) { Text(stringResource(R.string.copy)) }
                },
                properties = SecretDialog,
            )
        }
        is DrivePrompt.EnterRecoveryKey -> {
            var code by rememberSaveable { mutableStateOf("") }
            // All 29 characters of a key fit on one line in a dialog on a narrow phone at this size.
            val keyStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp)
            AlertDialog(
                onDismissRequest = drive::dismissPrompt,
                title = { Text(stringResource(R.string.enter_recovery_key_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.enter_recovery_key_message))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            singleLine = true,
                            isError = prompt.wrong,
                            placeholder = {
                                Text(stringResource(R.string.recovery_key_hint), style = keyStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            },
                            supportingText = { if (prompt.wrong) Text(stringResource(R.string.recovery_key_wrong)) },
                            textStyle = keyStyle,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val entered = code
                        if (!drive.checkRecoveryKey(entered)) return@TextButton
                        drive.hidePrompt()
                        if (vault.exists) openVault { drive.adopt(entered, vault.keys()) } else drive.adopt(entered, null)
                    }) { Text(stringResource(R.string.drive_continue)) }
                },
                dismissButton = { TextButton(onClick = drive::dismissPrompt) { Text(stringResource(R.string.cancel)) } },
                properties = SecretDialog,
            )
        }
    }
}

/** Set on the dialog itself: it opens in the same frame as the prompt, before any flag on the activity would apply. */
private val SecretDialog = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

private const val CLIPBOARD_SECONDS = 60L

private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText(context.getString(R.string.recovery_key_title), text)
    // Keeps the key out of the clipboard preview Android 13 and up show on screen.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    val app = context.applicationContext
    Handler(Looper.getMainLooper()).postDelayed({ clearSecret(app, text) }, CLIPBOARD_SECONDS * 1000)
}

/**
 * Empties the clipboard if it still holds [text], so keyboards and clipboard history don't keep the key. Android
 * hides the clipboard from apps in the background, so this only works while Notes is open; then it is left alone.
 */
private fun clearSecret(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val current = runCatching { clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull()
    if (current != text) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) clipboard.clearPrimaryClip() else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
}
