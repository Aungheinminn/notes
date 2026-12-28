package com.aungheinmin.notes.ui

import android.graphics.BitmapFactory
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.exceptions.ClearCredentialException
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.BuildConfig
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.AccountDeletion
import com.aungheinmin.notes.data.AccountRepository
import com.aungheinmin.notes.data.AccountState
import com.aungheinmin.notes.data.AppLanguage
import com.aungheinmin.notes.data.AutoBackupInterval
import com.aungheinmin.notes.data.GoogleProfile
import com.aungheinmin.notes.data.NoteSort
import com.aungheinmin.notes.data.PinMode
import com.aungheinmin.notes.data.Vault
import com.aungheinmin.notes.data.driveEmail
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.data.SyncAccess
import com.aungheinmin.notes.data.SyncInfo
import com.aungheinmin.notes.data.SyncRequestResult
import com.aungheinmin.notes.data.TextSize
import com.aungheinmin.notes.data.ThemeMode
import com.aungheinmin.notes.data.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    account: AccountRepository,
    vault: Vault,
    drive: DriveBackupController,
    onBack: () -> Unit,
    onPin: (PinMode) -> Unit,
    /** Asks for the PIN, or the phone's lock, and runs its argument while the vault is open. */
    onOpenVault: (() -> Unit) -> Unit,
    /** Sets a first PIN on a vault that is already open. */
    onSetUpPin: () -> Unit,
    message: Int? = null,
    onMessageShown: () -> Unit = {},
    syncInfo: SyncInfo? = null,
    /** Null when there is no server account to delete. */
    accountDeletion: AccountDeletion? = null,
    /** Null in a build that can't update itself. */
    updater: Updater? = null,
    onUpdate: () -> Unit = {},
) {
    val hasPin by vault.hasPin.collectAsStateWithLifecycle()
    var confirmRemovePin by rememberSaveable { mutableStateOf(false) }
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val sort by settings.sort.collectAsStateWithLifecycle()
    val groupByDate by settings.groupByDate.collectAsStateWithLifecycle()
    val lineDividers by settings.lineDividers.collectAsStateWithLifecycle()
    val noteColors by settings.noteColors.collectAsStateWithLifecycle()
    val textSize by settings.textSize.collectAsStateWithLifecycle()
    val language by settings.language.collectAsStateWithLifecycle()
    val autoBackup by settings.autoBackup.collectAsStateWithLifecycle()
    val accountState by account.state.collectAsStateWithLifecycle()
    val syncAccess by account.syncAccess.collectAsStateWithLifecycle()
    val syncOn by settings.syncOn.collectAsStateWithLifecycle()
    val update = updater?.available?.collectAsStateWithLifecycle()?.value
    var checkingUpdate by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var picking by remember { mutableStateOf(false) }
    var requestingSync by remember { mutableStateOf(false) }
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAccount by rememberSaveable { mutableStateOf(false) }
    // Read with the access, which changes whenever the session comes or goes.
    val hasServerAccount = remember(accountState, syncAccess) { account.sessionToken() != null }
    val deletingAccount = accountDeletion?.running?.collectAsStateWithLifecycle()?.value == true

    LaunchedEffect(Unit) { account.refresh() }

    fun showText(message: String, retry: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message,
                actionLabel = retry?.let { context.getString(R.string.retry) },
            )
            if (result == SnackbarResult.ActionPerformed) retry?.invoke()
        }
    }

    fun showMessage(@StringRes message: Int, retry: (() -> Unit)? = null) = showText(context.getString(message), retry)

    val driveState by drive.state.collectAsStateWithLifecycle()
    val driveEmail = accountState.driveEmail
    val driveAccess = rememberDriveAccess(driveEmail) {
        showMessage(R.string.drive_access_failed)
    }

    LaunchedEffect(driveState.message) {
        driveState.message?.let {
            showText(context.getString(it.text, *it.args.toTypedArray()))
            drive.messageShown()
        }
    }

    LaunchedEffect(driveState.needsPin) {
        if (driveState.needsPin) {
            drive.pinOffered()
            onSetUpPin()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            showMessage(it)
            onMessageShown()
        }
    }

    fun finishSignIn(idToken: String, profile: GoogleProfile) {
        scope.launch {
            if (!account.signIn(idToken, profile)) showMessage(R.string.sign_in_failed) { finishSignIn(idToken, profile) }
        }
    }

    fun startSignIn() {
        if (picking) return
        if (!isGoogleSignInConfigured || !account.isConfigured) {
            showMessage(R.string.sign_in_not_set_up)
            return
        }
        picking = true
        scope.launch {
            val result = try {
                requestGoogleSignIn(context, credentialManager)
            } finally {
                picking = false
            }
            when (result) {
                is GoogleSignInResult.Success -> finishSignIn(result.idToken, result.profile)
                GoogleSignInResult.Cancelled -> Unit
                GoogleSignInResult.NoAccount -> showMessage(R.string.sign_in_no_account)
                GoogleSignInResult.Failed -> showMessage(R.string.sign_in_google_failed) { startSignIn() }
            }
        }
    }

    fun requestSync() {
        if (picking || requestingSync) return
        requestingSync = true
        scope.launch {
            try {
                // The server only believes a fresh Google token, and the one from signing in is long gone.
                when (val result = requestGoogleSignIn(context, credentialManager)) {
                    is GoogleSignInResult.Success -> when (account.requestSync(result.idToken, result.profile)) {
                        SyncRequestResult.SENT -> Unit
                        SyncRequestResult.OTHER_ACCOUNT -> showMessage(R.string.sync_request_other_account)
                        SyncRequestResult.FAILED -> showMessage(R.string.sync_request_failed) { requestSync() }
                    }
                    GoogleSignInResult.Cancelled -> Unit
                    GoogleSignInResult.NoAccount -> showMessage(R.string.sign_in_no_account)
                    GoogleSignInResult.Failed -> showMessage(R.string.sync_request_failed) { requestSync() }
                }
            } finally {
                requestingSync = false
            }
        }
    }

    fun forgetGoogleCredential() {
        scope.launch {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: ClearCredentialException) {
            }
        }
    }

    fun deleteAccount() {
        val deletion = accountDeletion ?: return
        scope.launch {
            when (deletion.delete()) {
                true -> {
                    forgetGoogleCredential()
                    showMessage(R.string.account_deleted)
                }
                false -> showMessage(R.string.delete_account_failed) { deleteAccount() }
                null -> Unit
            }
        }
    }

    fun checkForUpdate(updater: Updater) {
        checkingUpdate = true
        scope.launch {
            try {
                if (!updater.check()) showMessage(R.string.up_to_date)
            } catch (e: IOException) {
                showMessage(R.string.update_check_failed)
            } finally {
                checkingUpdate = false
            }
        }
    }

    val themes = listOf(
        ThemeMode.SYSTEM to stringResource(R.string.theme_system),
        ThemeMode.LIGHT to stringResource(R.string.theme_light),
        ThemeMode.DARK to stringResource(R.string.theme_dark),
    )
    val languages = listOf(
        AppLanguage.SYSTEM to stringResource(R.string.language_system),
        AppLanguage.ENGLISH to stringResource(R.string.language_english),
        AppLanguage.BURMESE to stringResource(R.string.language_burmese),
    )
    val autoBackups = listOf(
        AutoBackupInterval.OFF to stringResource(R.string.auto_backup_off),
        AutoBackupInterval.DAILY to stringResource(R.string.auto_backup_daily),
        AutoBackupInterval.EVERY_3_DAYS to stringResource(R.string.auto_backup_every_3_days),
        AutoBackupInterval.WEEKLY to stringResource(R.string.auto_backup_weekly),
    )
    val sorts = listOf(
        NoteSort.EDITED to stringResource(R.string.sort_edited),
        NoteSort.CREATED to stringResource(R.string.sort_created),
        NoteSort.TITLE to stringResource(R.string.sort_title),
    )
    val textSizes = listOf(
        TextSize.SMALL to stringResource(R.string.text_size_small),
        TextSize.MEDIUM to stringResource(R.string.text_size_medium),
        TextSize.LARGE to stringResource(R.string.text_size_large),
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            NotesIcons.Back,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item { SectionHeader(stringResource(R.string.account)) }
            when (val state = accountState) {
                is AccountState.SignedIn -> {
                    item {
                        GroupedRow(index = 0, count = 2, onClick = {}, enabled = false) {
                            ProfileRow(state)
                        }
                    }
                    item {
                        GroupedRow(index = 1, count = 2, onClick = { confirmSignOut = true }, enabled = !deletingAccount) {
                            Text(
                                stringResource(R.string.sign_out),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f).alpha(if (deletingAccount) 0.38f else 1f),
                            )
                        }
                    }
                }
                AccountState.SignedOut, AccountState.SigningIn -> item {
                    val signingIn = state == AccountState.SigningIn
                    GroupedRow(index = 0, count = 1, onClick = { startSignIn() }, enabled = !signingIn) {
                        GoogleMark(Modifier.alpha(if (signingIn) 0.38f else 1f))
                        Text(
                            stringResource(if (signingIn) R.string.signing_in else R.string.sign_in_with_google),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (signingIn) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (signingIn) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(NotesIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Footnote(stringResource(if (account.syncsNotes) R.string.sign_in_footnote_sync else R.string.sign_in_footnote))
                }
            }

            if (accountState is AccountState.SignedIn && account.syncsNotes) {
                item { SectionHeader(stringResource(R.string.sync_section)) }
                item {
                    when (syncAccess) {
                        SyncAccess.NONE -> {
                            GroupedRow(index = 0, count = 1, onClick = { requestSync() }, enabled = !requestingSync && !deletingAccount) {
                                Text(
                                    stringResource(R.string.sync_request),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (requestingSync) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                            Footnote(stringResource(R.string.sync_request_footnote))
                        }
                        SyncAccess.REQUESTED -> {
                            SyncStatusRow(R.string.sync_requested)
                            Footnote(stringResource(R.string.sync_requested_footnote))
                        }
                        SyncAccess.APPROVED -> {
                            GroupedRow(index = 0, count = 1, onClick = { settings.setSyncOn(!syncOn) }, enabled = !deletingAccount) {
                                Text(stringResource(R.string.sync_switch), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Switch(checked = syncOn, onCheckedChange = { settings.setSyncOn(it) }, enabled = !deletingAccount)
                            }
                            val line = if (syncOn) syncInfo?.let { syncLine(it) } else stringResource(R.string.sync_off_footnote)
                            line?.let { Footnote(it) }
                        }
                        SyncAccess.BLOCKED -> {
                            SyncStatusRow(R.string.sync_blocked)
                            Footnote(stringResource(R.string.sync_blocked_footnote))
                        }
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.drive_section)) }
            item { DriveRows(driveState, drive, vault, signedIn = driveEmail != null, driveAccess) }
            if (driveEmail != null) {
                item { SectionHeader(stringResource(R.string.auto_backup)) }
                autoBackups.forEachIndexed { i, (value, label) ->
                    item {
                        ChoiceRow(i, autoBackups.size, label, selected = autoBackup == value) { settings.setAutoBackup(value) }
                    }
                }
                item {
                    val paused = driveState.autoPaused && autoBackup != AutoBackupInterval.OFF
                    Footnote(stringResource(if (paused) R.string.auto_backup_paused else R.string.auto_backup_footnote))
                }
            }

            item { SectionHeader(stringResource(R.string.appearance)) }
            themes.forEachIndexed { i, (mode, label) ->
                item {
                    ChoiceRow(i, themes.size, label, selected = themeMode == mode) { settings.setThemeMode(mode) }
                }
            }

            item { SectionHeader(stringResource(R.string.language)) }
            languages.forEachIndexed { i, (value, label) ->
                item {
                    ChoiceRow(i, languages.size, label, selected = language == value) { settings.setLanguage(value) }
                }
            }

            item { SectionHeader(stringResource(R.string.sort_by)) }
            sorts.forEachIndexed { i, (value, label) ->
                item {
                    ChoiceRow(i, sorts.size, label, selected = sort == value) { settings.setSort(value) }
                }
            }

            item {
                val enabled = sort != NoteSort.TITLE
                Box(Modifier.padding(top = 20.dp)) {
                    GroupedRow(index = 0, count = 1, onClick = { if (enabled) settings.setGroupByDate(!groupByDate) }) {
                        Text(
                            stringResource(R.string.group_by_date),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = groupByDate && enabled,
                            onCheckedChange = { settings.setGroupByDate(it) },
                            enabled = enabled,
                        )
                    }
                }
                if (!enabled) Footnote(stringResource(R.string.group_by_date_title_hint))
            }

            item { SectionHeader(stringResource(R.string.text_size)) }
            textSizes.forEachIndexed { i, (value, label) ->
                item {
                    ChoiceRow(i, textSizes.size, label, selected = textSize == value) { settings.setTextSize(value) }
                }
            }

            item { SectionHeader(stringResource(R.string.editor_section)) }
            item {
                GroupedRow(index = 0, count = 1, onClick = { settings.setLineDividers(!lineDividers) }) {
                    Text(stringResource(R.string.line_dividers), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = lineDividers, onCheckedChange = { settings.setLineDividers(it) })
                }
                Footnote(stringResource(R.string.line_dividers_hint))
            }
            item {
                Box(Modifier.padding(top = 20.dp)) {
                    GroupedRow(index = 0, count = 1, onClick = { settings.setNoteColors(!noteColors) }) {
                        Text(stringResource(R.string.note_colors_setting), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Switch(checked = noteColors, onCheckedChange = { settings.setNoteColors(it) })
                    }
                }
                Footnote(stringResource(R.string.note_colors_setting_hint))
            }

            item { SectionHeader(stringResource(R.string.locked_notes)) }
            item {
                val rows = if (hasPin) 2 else 1
                GroupedRow(index = 0, count = rows, onClick = { onPin(if (hasPin) PinMode.CHANGE else PinMode.CREATE) }) {
                    Text(
                        stringResource(if (hasPin) R.string.change_pin else R.string.set_up_pin),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(NotesIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (hasPin) {
                    GroupedRow(index = 1, count = rows, onClick = {
                        // Without a PIN the phone's lock is the only way into locked notes, so it has to exist.
                        if (vault.phoneLockAvailable) confirmRemovePin = true else showMessage(R.string.remove_pin_needs_screen_lock)
                    }) {
                        Text(
                            stringResource(R.string.remove_pin),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.about)) }
            item {
                val rows = if (updater != null) 2 else 1
                GroupedRow(index = 0, count = rows, onClick = {}, enabled = false) {
                    Text(
                        stringResource(R.string.version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (updater != null) {
                    GroupedRow(
                        index = 1,
                        count = rows,
                        onClick = { if (update != null) onUpdate() else checkForUpdate(updater) },
                        enabled = !checkingUpdate,
                    ) {
                        Text(
                            when {
                                checkingUpdate -> stringResource(R.string.checking_updates)
                                update != null -> stringResource(R.string.update_to, update.version)
                                else -> stringResource(R.string.check_updates)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        if (checkingUpdate) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }

            if (accountState is AccountState.SignedIn && accountDeletion != null && hasServerAccount) {
                item {
                    Box(Modifier.padding(top = 24.dp)) {
                        GroupedRow(index = 0, count = 1, onClick = { confirmDeleteAccount = true }, enabled = !deletingAccount) {
                            Text(
                                stringResource(R.string.delete_account),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            if (deletingAccount) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }

    DriveDialogs(driveState, drive, vault, driveAccess, onOpenVault)

    if (confirmRemovePin) {
        AlertDialog(
            onDismissRequest = { confirmRemovePin = false },
            title = { Text(stringResource(R.string.remove_pin_title)) },
            text = { Text(stringResource(R.string.remove_pin_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemovePin = false
                    onPin(PinMode.REMOVE)
                }) {
                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemovePin = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.sign_out_title)) },
            text = { Text(stringResource(if (syncAccess == SyncAccess.APPROVED) R.string.sign_out_message_sync else R.string.sign_out_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    account.signOut()
                    forgetGoogleCredential()
                }) {
                    Text(stringResource(R.string.sign_out), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmDeleteAccount && accountState is AccountState.SignedIn) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAccount = false },
            title = { Text(stringResource(R.string.delete_account_title)) },
            text = { Text(stringResource(R.string.delete_account_message)) },
            confirmButton = {
                var secondsLeft by remember { mutableIntStateOf(DELETE_ACCOUNT_WAIT_SECONDS) }
                LaunchedEffect(Unit) {
                    while (secondsLeft > 0) {
                        delay(1000)
                        secondsLeft--
                    }
                }
                TextButton(
                    onClick = {
                        confirmDeleteAccount = false
                        deleteAccount()
                    },
                    enabled = secondsLeft == 0,
                ) {
                    if (secondsLeft > 0) {
                        Text(stringResource(R.string.delete_countdown, secondsLeft))
                    } else {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAccount = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private const val DELETE_ACCOUNT_WAIT_SECONDS = 5

@Composable
private fun SyncStatusRow(@StringRes text: Int) {
    GroupedRow(index = 0, count = 1, onClick = {}, enabled = false) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GoogleMark(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.google_mark),
            color = GoogleBlue,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

private val GoogleBlue = Color(0xFF4285F4)

@Composable
private fun RowScope.ProfileRow(state: AccountState.SignedIn) {
    val title = state.name ?: state.email.orEmpty()
    Avatar(initial = title.firstOrNull()?.uppercaseChar()?.toString().orEmpty(), photoUrl = state.photoUrl)
    Column(Modifier.weight(1f)) {
        Text(myanmarText(title), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.name != null && state.email != null) {
            Text(
                state.email,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Avatar(initial: String, photoUrl: String?) {
    val photo by produceState<ImageBitmap?>(null, photoUrl) {
        value = photoUrl?.let { loadPhoto(it) }
    }
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = photo
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(initial, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** Fetched each time Settings opens rather than cached, so nothing about the account is written to disk. */
private suspend fun loadPhoto(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    if (!url.startsWith("https://")) return@withContext null
    try {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            connection.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
        } finally {
            connection.disconnect()
        }
    } catch (e: IOException) {
        null
    }
}

@Composable
private fun ChoiceRow(index: Int, count: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    GroupedRow(index = index, count = count, onClick = onClick) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) Icon(NotesIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Footnote(text: String, top: Dp = 8.dp) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = top),
    )
}
