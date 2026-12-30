package com.aungheinmin.notes

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.data.AppLanguage
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.DEFAULT_FOLDER_NAME
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.PinMode
import com.aungheinmin.notes.data.Settings
import com.aungheinmin.notes.ui.EditorScreen
import com.aungheinmin.notes.ui.FoldersScreen
import com.aungheinmin.notes.ui.LabelsScreen
import com.aungheinmin.notes.ui.NotesScreen
import com.aungheinmin.notes.ui.PinScreen
import com.aungheinmin.notes.ui.rememberDeviceCredentialCheck
import com.aungheinmin.notes.ui.RecentlyDeletedScreen
import com.aungheinmin.notes.ui.SettingsScreen
import com.aungheinmin.notes.ui.SyncUi
import com.aungheinmin.notes.ui.UpdateDialog
import com.aungheinmin.notes.ui.theme.LocalNoteColors
import com.aungheinmin.notes.ui.theme.isDarkTheme
import com.aungheinmin.notes.ui.theme.NotesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Serializable
import java.util.Locale
import java.util.UUID

/** Serializable so the back stack survives rotation and process death through rememberSaveable. */
private sealed interface Screen : Serializable {
    data object Folders : Screen
    data class Notes(
        val folderId: Long?,
        val focusSearch: Boolean = false,
        val color: NoteColor? = null,
        val labelId: Long? = null,
        val priority: Boolean = false,
    ) : Screen
    data class Editor(
        val draftKey: String,
        val noteId: Long?,
        val folderId: Long,
        val labelId: Long? = null,
        val locked: Boolean = false,
        val priority: Boolean = false,
    ) : Screen
    data object LockedNotes : Screen

    /**
     * [then] is the flow a Forgot PIN reset came from, [lockNoteId] the note waiting to be locked once a first PIN
     * exists, and [changedNotice] says the PIN was just reset. [returnAfter] unlocks only to hand the open vault
     * to the screen below, such as a Google Drive backup, instead of showing Locked notes.
     */
    data class Pin(
        val mode: PinMode,
        val then: PinMode? = null,
        val lockNoteId: Long? = null,
        val changedNotice: Boolean = false,
        val returnAfter: Boolean = false,
    ) : Screen
    data object Labels : Screen
    data object RecentlyDeleted : Screen
    data object Settings : Screen
}

/**
 * Closes the Locked notes list and everything opened from it, so they ask for the PIN again. A reset screen goes
 * too: it is only reached by passing the phone's lock just now, and must not wait around for someone else.
 */
private fun List<Screen>.relocked(): List<Screen> {
    val i = indexOfFirst { it == Screen.LockedNotes || (it is Screen.Pin && it.mode == PinMode.RESET) }
    return if (i < 0) this else take(i)
}

class MainActivity : ComponentActivity() {
    private lateinit var startLanguage: AppLanguage

    /** A note to open from outside the app; [noteId] null starts a new one. */
    private class NoteRequest(val noteId: Long?)

    private val requested = MutableStateFlow<NoteRequest?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Reopened from Recents, a finished window is started with its first intent again, which has been dealt with.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            EntryActivity.ACTION_NEW_NOTE -> requested.value = NoteRequest(null)
            EntryActivity.ACTION_SAVE_SHARED -> saveShared(intent.getStringExtra(EntryActivity.EXTRA_BODY))
        }
    }

    private fun saveShared(body: String?) {
        if (body.isNullOrBlank()) {
            Toast.makeText(this, R.string.nothing_to_save, Toast.LENGTH_LONG).show()
            return
        }
        val repository = (application as NotesApp).repository
        // In the app's scope: closing the window must not lose what was shared.
        repository.scope.launch {
            val id = repository.createNote(DEFAULT_FOLDER_ID, body)
            requested.value = NoteRequest(id)
            val folder = repository.folderSummaries().first().firstOrNull { it.id == DEFAULT_FOLDER_ID }?.name ?: DEFAULT_FOLDER_NAME
            withContext(Dispatchers.Main) {
                val name = if (folder == DEFAULT_FOLDER_NAME) getString(R.string.notes) else folder
                Toast.makeText(this@MainActivity, getString(R.string.saved_in_folder, name), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        startLanguage = Settings.language(newBase)
        val tag = startLanguage.tag
        if (tag == null) {
            Locale.setDefault(newBase.resources.configuration.locales[0])
            super.attachBaseContext(newBase)
            return
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onStart() {
        super.onStart()
        val app = application as NotesApp
        if (!app.recreating) app.onOpened()
        app.recreating = false
    }

    override fun onStop() {
        super.onStop()
        val app = application as NotesApp
        app.recreating = isChangingConfigurations
        // The open note's own ON_STOP save is launched first, and the sync's pull goes over the network before it
        // reads anything to send, so that save is in by then.
        if (!isChangingConfigurations) app.sync.syncInBackground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        enableEdgeToEdge()
        val app = application as NotesApp
        val repository = app.repository
        val settings = app.settings
        val account = app.account
        val vault = app.vault
        val drive = app.drive
        val kashy = app.kashy
        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val sort by settings.sort.collectAsStateWithLifecycle()
            val groupByDate by settings.groupByDate.collectAsStateWithLifecycle()
            val pinnedCollapsed by settings.pinnedCollapsed.collectAsStateWithLifecycle()
            val lineDividers by settings.lineDividers.collectAsStateWithLifecycle()
            val noteColors by settings.noteColors.collectAsStateWithLifecycle()
            val textSize by settings.textSize.collectAsStateWithLifecycle()
            val language by settings.language.collectAsStateWithLifecycle()
            val hasPin by vault.hasPin.collectAsStateWithLifecycle()
            val canSync by app.canSync.collectAsStateWithLifecycle(false)
            val syncStatus by app.sync.status.collectAsStateWithLifecycle()
            val syncInfo by remember { app.syncInfo }.collectAsStateWithLifecycle(null)
            val update = app.updater?.available?.collectAsStateWithLifecycle()?.value
            var askingUpdate by rememberSaveable { mutableStateOf(false) }
            val syncUi = if (canSync) {
                SyncUi(syncStatus, onRefresh = { app.sync.sync() }, onRetry = { app.sync.retry() })
            } else {
                null
            }
            LaunchedEffect(language) { if (language != startLanguage) recreate() }
            val dark = isDarkTheme(themeMode)
            var stack by rememberSaveable(
                stateSaver = Saver<List<Screen>, ArrayList<Screen>>(
                    save = { ArrayList(it) },
                    // A restored process would otherwise reopen locked notes without asking for the PIN.
                    restore = { it.relocked() },
                ),
            ) { mutableStateOf<List<Screen>>(listOf(Screen.Folders)) }
            val request by requested.collectAsStateWithLifecycle()
            LaunchedEffect(request) {
                val r = request ?: return@LaunchedEffect
                requested.value = null
                // From the home screen up, so nothing locked stays open underneath. A note that was open saves as it closes.
                stack = listOf(Screen.Folders, Screen.Editor(UUID.randomUUID().toString(), r.noteId, DEFAULT_FOLDER_ID))
            }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                if (!isChangingConfigurations) stack = stack.relocked()
            }
            // The keys stay in memory only while locked notes or a PIN screen are showing.
            LaunchedEffect(stack) {
                if (stack.none { it == Screen.LockedNotes || it is Screen.Pin }) vault.close()
            }
            // Keeps locked notes and PIN entry out of screenshots, screen recordings and the Recent apps preview.
            val secure = stack.any { it == Screen.LockedNotes } || stack.last() is Screen.Pin
            DisposableEffect(secure) {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                onDispose {}
            }
            // The PIN screen is black in both themes, so its bar icons are always light.
            val darkBars = dark || stack.last() is Screen.Pin
            // enableEdgeToEdge() alone follows the system theme, so the bar icons would vanish when the app's
            // theme is set the other way.
            DisposableEffect(darkBars) {
                val style = if (darkBars) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            NotesTheme(dark) { CompositionLocalProvider(LocalNoteColors provides noteColors) {
                var message by remember { mutableStateOf<Int?>(null) }
                val toast = { text: Int -> Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show() }
                var afterPhoneCheck by remember { mutableStateOf<(() -> Unit)?>(null) }
                val phoneCheck = rememberDeviceCredentialCheck(
                    onVerified = { afterPhoneCheck?.invoke(); afterPhoneCheck = null },
                    onNoScreenLock = { afterPhoneCheck = null; toast(R.string.no_screen_lock) },
                )
                // Opens the vault with the phone's lock, for when no PIN is set or one is being set up again.
                val withPhone = { then: () -> Unit ->
                    afterPhoneCheck = { if (vault.unlockWithPhone()) then() else toast(R.string.phone_lock_failed) }
                    phoneCheck()
                }
                // Not saved: after process death the PIN screen just goes back to where it came from.
                var afterVaultOpen by remember { mutableStateOf<(() -> Unit)?>(null) }
                val push = { s: Screen -> stack = stack + s }
                val replaceTop = { s: Screen -> stack = stack.dropLast(1) + s }
                val pop = {
                    val rest = stack.dropLast(1)
                    // A search opened from the home or Labels screen is gone once the note leaves composition (its
                    // query isn't kept), so leaving a note opened from it goes back to where the search started.
                    val searchBelow = stack.last() is Screen.Editor && (rest.lastOrNull() as? Screen.Notes)?.focusSearch == true
                    stack = if (searchBelow) rest.dropLast(1) else rest
                }
                val newNote = { folderId: Long, labelId: Long?, locked: Boolean ->
                    push(Screen.Editor(UUID.randomUUID().toString(), null, folderId, labelId, locked))
                }
                BackHandler(enabled = stack.size > 1, onBack = pop)

                when (val screen = stack.last()) {
                    is Screen.Folders -> FoldersScreen(
                        repository = repository,
                        onOpenFolder = { push(Screen.Notes(it)) },
                        onOpenLocked = {
                            when {
                                vault.hasPin.value -> push(Screen.Pin(PinMode.UNLOCK))
                                // No PIN: the phone's own lock is what opens them.
                                vault.exists -> withPhone { push(Screen.LockedNotes) }
                                else -> push(Screen.LockedNotes)
                            }
                        },
                        onOpenColor = { push(Screen.Notes(null, color = it)) },
                        onOpenRecentlyDeleted = { push(Screen.RecentlyDeleted) },
                        onOpenPriority = { push(Screen.Notes(null, priority = true)) },
                        onOpenLabels = { push(Screen.Labels) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID, null, false) },
                        onOpenSettings = { push(Screen.Settings) },
                        onSearch = { push(Screen.Notes(null, focusSearch = true)) },
                        sync = syncUi,
                        updateVersion = update?.version,
                        onUpdate = { askingUpdate = true },
                    )
                    is Screen.Notes -> NotesScreen(
                        repository = repository,
                        kashy = kashy,
                        folderId = screen.folderId,
                        labelId = screen.labelId,
                        priority = screen.priority,
                        sort = sort,
                        groupByDate = groupByDate,
                        pinnedCollapsed = pinnedCollapsed,
                        onPinnedCollapsedChange = settings::setPinnedCollapsed,
                        focusSearch = screen.focusSearch,
                        initialColor = screen.color,
                        onBack = pop,
                        onOpenNote = { push(Screen.Editor(UUID.randomUUID().toString(), it.id, it.folderId)) },
                        onNewNote = {
                            val folder = screen.folderId ?: DEFAULT_FOLDER_ID
                            push(Screen.Editor(UUID.randomUUID().toString(), null, folder, screen.labelId, priority = screen.priority))
                        },
                        canLock = hasPin || vault.exists,
                        onLockNeedsPin = { push(Screen.Pin(PinMode.CREATE, lockNoteId = it)) },
                        message = message,
                        onMessageShown = { message = null },
                        sync = syncUi,
                    )
                    is Screen.LockedNotes -> NotesScreen(
                        repository = repository,
                        kashy = kashy,
                        folderId = null,
                        labelId = null,
                        sort = sort,
                        groupByDate = groupByDate,
                        pinnedCollapsed = pinnedCollapsed,
                        onPinnedCollapsedChange = settings::setPinnedCollapsed,
                        focusSearch = false,
                        initialColor = null,
                        onBack = pop,
                        onOpenNote = { push(Screen.Editor(UUID.randomUUID().toString(), it.id, it.folderId)) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID, null, true) },
                        locked = true,
                        canLock = true,
                    )
                    is Screen.Pin -> key(screen) {
                        PinScreen(
                            mode = screen.mode,
                            vault = vault,
                            title = when (screen.mode) {
                                PinMode.CHANGE -> stringResource(R.string.change_pin)
                                PinMode.REMOVE -> stringResource(R.string.remove_pin)
                                PinMode.CREATE -> stringResource(if (screen.lockNoteId != null) R.string.lock_note else R.string.set_up_pin)
                                PinMode.UNLOCK, PinMode.RESET -> if (screen.returnAfter) stringResource(R.string.drive_section) else null
                            },
                            showChangedNotice = screen.changedNotice,
                            onDone = {
                                when (screen.mode) {
                                    PinMode.UNLOCK -> if (screen.returnAfter) {
                                        val then = afterVaultOpen
                                        afterVaultOpen = null
                                        then?.invoke()
                                        pop()
                                    } else {
                                        replaceTop(Screen.LockedNotes)
                                    }
                                    PinMode.CREATE -> {
                                        val id = screen.lockNoteId
                                        if (id != null) repository.scope.launch { repository.lock(listOf(id)) }
                                        message = if (id != null) R.string.note_locked_hidden else R.string.pin_created
                                        pop()
                                    }
                                    PinMode.CHANGE -> { message = R.string.pin_changed; pop() }
                                    PinMode.REMOVE -> { message = R.string.pin_removed; pop() }
                                    // The phone's lock only allowed a new PIN; getting in still takes that PIN.
                                    PinMode.RESET -> {
                                        val then = screen.then
                                        if (then != null && (then == PinMode.UNLOCK || then == PinMode.REMOVE)) {
                                            // Opened by the phone's lock only to set the PIN; getting in takes the new PIN.
                                            vault.close()
                                            replaceTop(Screen.Pin(then, changedNotice = true, returnAfter = screen.returnAfter))
                                        } else {
                                            message = R.string.pin_changed
                                            pop()
                                        }
                                    }
                                }
                            },
                            onForgotVerified = {
                                if (vault.unlockWithPhone()) {
                                    replaceTop(Screen.Pin(PinMode.RESET, then = screen.mode, returnAfter = screen.returnAfter))
                                } else {
                                    toast(R.string.phone_lock_failed)
                                }
                            },
                            onClose = pop,
                        )
                    }
                    is Screen.Editor -> key(screen.draftKey) {
                        EditorScreen(
                            repository = repository,
                            kashy = kashy,
                            draftKey = screen.draftKey,
                            noteId = screen.noteId,
                            folderId = screen.folderId,
                            labelId = screen.labelId,
                            locked = screen.locked,
                            priority = screen.priority,
                            lineDividers = lineDividers,
                            textSize = textSize,
                            onNoteCreated = { id ->
                                // Recorded in the saved back stack so a restored process reopens this note
                                // instead of starting another one.
                                val top = stack.last()
                                if (top is Screen.Editor && top.draftKey == screen.draftKey && top.noteId != id) {
                                    stack = stack.dropLast(1) + top.copy(noteId = id)
                                }
                            },
                            onClose = pop,
                        )
                    }
                    is Screen.Labels -> LabelsScreen(
                        repository = repository,
                        onBack = pop,
                        onOpenLabel = { push(Screen.Notes(null, labelId = it)) },
                        onNewNote = { newNote(DEFAULT_FOLDER_ID, null, false) },
                        onSearch = { push(Screen.Notes(null, focusSearch = true)) },
                    )
                    is Screen.RecentlyDeleted -> RecentlyDeletedScreen(repository = repository, onBack = pop)
                    is Screen.Settings -> SettingsScreen(
                        settings = settings,
                        account = account,
                        vault = vault,
                        drive = drive,
                        onBack = pop,
                        onPin = { mode ->
                            // A PIN set up again after it was removed needs the vault opened by the phone's lock.
                            if (mode == PinMode.CREATE && vault.exists) withPhone { push(Screen.Pin(mode)) } else push(Screen.Pin(mode))
                        },
                        onOpenVault = { then ->
                            when {
                                vault.isOpen -> then()
                                vault.hasPin.value -> {
                                    afterVaultOpen = then
                                    push(Screen.Pin(PinMode.UNLOCK, returnAfter = true))
                                }
                                vault.exists -> withPhone(then)
                                else -> then()
                            }
                        },
                        onSetUpPin = { push(Screen.Pin(PinMode.CREATE)) },
                        message = message,
                        onMessageShown = { message = null },
                        syncInfo = syncInfo,
                        accountDeletion = app.accountDeletion,
                        updater = app.updater,
                        onUpdate = { askingUpdate = true },
                    )
                }
                app.updater?.let { UpdateDialog(it, askingUpdate, onClose = { askingUpdate = false }) }
            } }
        }
    }
}
