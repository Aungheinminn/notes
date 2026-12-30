package com.aungheinmin.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.Kashy
import com.aungheinmin.notes.data.Note
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NoteSort
import com.aungheinmin.notes.data.SectionLabel
import com.aungheinmin.notes.data.arrangeNotes
import com.aungheinmin.notes.data.sortTime
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.filterChipColors
import com.aungheinmin.notes.data.labelsMatch
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.ui.theme.LocalNoteColors
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.swatch
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * [folderId] null shows every folder's notes; [labelId] narrows them to one label and
 * [priority] to priority notes. [initialColor] starts the list
 * filtered to that color. [locked] makes this the Locked notes list, which shows only locked notes; every other
 * list leaves them out, and has no search or new note. Lock note before any PIN was ever set calls [onLockNeedsPin]
 * so one can be set up first. [pinnedCollapsed] hides the Pinned section's notes everywhere but in search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    repository: NotesRepository,
    kashy: Kashy,
    folderId: Long?,
    labelId: Long?,
    sort: NoteSort,
    groupByDate: Boolean,
    pinnedCollapsed: Boolean,
    onPinnedCollapsedChange: (Boolean) -> Unit,
    focusSearch: Boolean,
    initialColor: NoteColor?,
    onBack: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onNewNote: () -> Unit,
    locked: Boolean = false,
    canLock: Boolean = false,
    onLockNeedsPin: (Long) -> Unit = {},
    priority: Boolean = false,
    message: Int? = null,
    onMessageShown: () -> Unit = {},
    sync: SyncUi? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val searchInput = remember { PlatformTextInputController() }
    var searchFocused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (focusSearch && !searchFocused) {
            // The bottom bar is laid out by Scaffold after composition, so wait a frame for the field to attach.
            withFrameNanos {}
            searchInput.focus()
            searchFocused = true
        }
    }
    val all by remember(folderId, labelId, locked, priority) { repository.notes(folderId, "", labelId, locked, priority) }.collectAsStateWithLifecycle(null)
    val notes by remember(folderId, labelId, locked, priority, query) { repository.notes(folderId, query, labelId, locked, priority) }.collectAsStateWithLifecycle(null)
    val label by remember(labelId) { labelId?.let(repository::label) ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val labels by remember { repository.labelSummaries() }.collectAsStateWithLifecycle(emptyList())
    val noteLabels by remember { repository.noteLabels() }.collectAsStateWithLifecycle(emptyMap())
    var creatingLabel by rememberSaveable { mutableStateOf(false) }
    var labelsFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var colorFilter by rememberSaveable { mutableStateOf(initialColor) }
    // Search suggestions: a Labels token, or a color or folder token picked on its own step.
    var labelsToken by rememberSaveable { mutableStateOf(false) }
    var colorToken by rememberSaveable { mutableStateOf<NoteColor?>(null) }
    var pickingColor by rememberSaveable { mutableStateOf(false) }
    var folderTokenId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickingFolder by rememberSaveable { mutableStateOf(false) }
    val folders by remember { repository.folderSummaries() }.collectAsStateWithLifecycle(emptyList())
    // Null again if a sync deletes the folder, which drops back to the folder step.
    val folderToken = folders.find { it.id == folderTokenId }
    // On this step the search field filters folder names instead of notes.
    val folderStep = pickingFolder && folderToken == null
    val listState = rememberLazyListState()
    val noteColors = LocalNoteColors.current
    LaunchedEffect(noteColors) {
        if (!noteColors) {
            colorFilter = null
            colorToken = null
            pickingColor = false
        }
    }
    var searching by remember { mutableStateOf(false) }
    // One level up: color or folder results -> colors or folders -> Suggested.
    val searchBack: () -> Unit = {
        when {
            colorToken != null -> { colorToken = null; pickingColor = true }
            folderToken != null -> { folderTokenId = null; query = ""; listState.requestScrollToItem(0) }
            labelsToken -> labelsToken = false
            pickingFolder -> { pickingFolder = false; query = "" }
            else -> pickingColor = false
        }
    }
    val clearSuggestion = {
        labelsToken = false
        colorToken = null
        pickingColor = false
        folderTokenId = null
        pickingFolder = false
    }
    BackHandler(enabled = labelsToken || colorToken != null || pickingColor || pickingFolder, onBack = searchBack)
    val folder by remember(folderId) { folderId?.let(repository::folder) ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)

    var menuFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var moving by rememberSaveable { mutableStateOf<Long?>(null) }

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val screenScope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.undo)
    val announce = { text: String, undo: () -> Unit ->
        screenScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(text, actionLabel = undoLabel, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
        }
    }
    LaunchedEffect(message) {
        message?.let {
            // Launched apart from this effect, which restarts as soon as the message is marked shown.
            screenScope.launch { snackbar.showSnackbar(context.getString(it), duration = SnackbarDuration.Short) }
            onMessageShown()
        }
    }
    val folderNames = folders.associate { it.id to folderName(it.id, it.name) }
    val lockedMessage = stringResource(R.string.note_locked_hidden)
    val priorityAdded = stringResource(R.string.priority_added)
    val priorityRemoved = stringResource(R.string.priority_removed)
    val unlockedMessage = { folder: Long -> context.getString(R.string.note_unlocked, folderNames[folder].orEmpty()) }

    val title = when {
        locked -> stringResource(R.string.locked_notes)
        priority -> stringResource(R.string.priority_sync)
        labelId != null -> label?.name.orEmpty()
        folderId == null -> stringResource(R.string.all_notes)
        else -> folder?.let { folderName(it.id, it.name) }.orEmpty()
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pinnedSeen = remember { PinnedSeen() }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (!searching) LargeTopAppBar(
                title = { Text(myanmarText(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
        bottomBar = {
            if (!locked) SearchBottomBar(
                query = query,
                onQueryChange = {
                    query = it
                    if (folderStep) listState.requestScrollToItem(0)
                },
                onCompose = onNewNote,
                onNewLabel = { creatingLabel = true },
                searchController = searchInput,
                token = when {
                    labelsToken -> SearchToken(stringResource(R.string.labels))
                    folderToken != null -> SearchToken(folderName(folderToken.id, folderToken.name), icon = NotesIcons.Folder)
                    folderStep -> SearchToken(stringResource(R.string.folders), icon = NotesIcons.Folder)
                    noteColors -> colorToken?.let { SearchToken(stringResource(it.label), it.swatch) }
                    else -> null
                },
                onClearToken = clearSuggestion,
                onTokenBackspace = searchBack,
                stepActive = noteColors && pickingColor,
                onClose = clearSuggestion,
                onSearchingChange = { searching = it },
            )
        },
    ) { padding ->
        // A newly pinned note moves into Pinned at the top. The list otherwise holds on to the first note it was
        // showing, which leaves the new Pinned section scrolled out of sight above it.
        val pinnedNow = all?.filter { it.pinned }?.mapTo(HashSet()) { it.id }
        if (pinnedNow != null) {
            val before = pinnedSeen.ids
            if (before != null && !before.containsAll(pinnedNow)) listState.requestScrollToItem(0)
            pinnedSeen.ids = pinnedNow
        }
        // The bottom bar floats, so the list runs on under it.
        SyncRefreshBox(sync, Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
            ) {
                val scope = all.orEmpty()
                // With colors off, a label's list has nothing to suggest, so it keeps showing its notes.
                val suggest = noteColors || labelId == null
                val suggesting = suggest && searching && query.isEmpty() && !labelsToken && folderToken == null && (!noteColors || colorToken == null)
                if (folderStep || suggesting) {
                    if (folderStep || (noteColors && pickingColor)) {
                        item(key = "suggested-back") {
                            TextButton(onClick = searchBack, modifier = Modifier.padding(start = 4.dp)) {
                                Icon(NotesIcons.Back, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(18.dp))
                                Text(stringResource(R.string.suggested))
                            }
                        }
                    }
                    if (folderStep) {
                        val shown = folders.filter { folderNames[it.id].orEmpty().contains(query.trim(), ignoreCase = true) }
                        item(key = "folders-header") { SectionHeader(stringResource(R.string.notes_in_folders)) }
                        itemsIndexed(shown, key = { _, folder -> "pick-folder-${folder.id}" }) { i, folder ->
                            FolderRow(
                                index = i,
                                count = shown.size,
                                leading = { FolderIcon(NotesIcons.Folder) },
                                name = folderName(folder.id, folder.name),
                                noteCount = folder.noteCount,
                                onClick = {
                                    folderTokenId = folder.id
                                    query = ""
                                    // The results would otherwise open as far down as the folder list was scrolled.
                                    listState.requestScrollToItem(0)
                                },
                            )
                        }
                        if (shown.isEmpty()) {
                            item(key = "no-folders") {
                                Text(
                                    stringResource(R.string.no_results),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                                )
                            }
                        }
                    } else if (noteColors && pickingColor) {
                        item(key = "colors-header") { SectionHeader(stringResource(R.string.notes_with_color)) }
                        val counts = colorCounts(scope)
                        itemsIndexed(counts, key = { _, (color, _) -> "pick-${color.name}" }) { i, (color, count) ->
                            FolderRow(
                                index = i,
                                count = counts.size,
                                leading = { Box(Modifier.padding(5.dp).size(14.dp).clip(CircleShape).background(color.swatch)) },
                                name = stringResource(color.label),
                                noteCount = count,
                                onClick = { colorToken = color },
                            )
                        }
                    } else {
                        item(key = "suggested") { SectionHeader(stringResource(R.string.suggested)) }
                        val rows = listOfNotNull(
                            if (folderId == null && labelId == null) Triple(NotesIcons.Folder, R.string.notes_in_folders, folders.size) else null,
                            if (labelId == null) Triple(NotesIcons.Tag, R.string.notes_with_labels, scope.count { !noteLabels[it.id].isNullOrEmpty() }) else null,
                            if (noteColors) Triple(NotesIcons.Palette, R.string.notes_with_color, scope.count { it.noteColor != NoteColor.DEFAULT }) else null,
                        )
                        itemsIndexed(rows, key = { _, row -> "suggestion-${row.second}" }) { i, (icon, name, count) ->
                            FolderRow(
                                index = i,
                                count = rows.size,
                                leading = { FolderIcon(icon) },
                                name = stringResource(name),
                                noteCount = count,
                                onClick = {
                                    when (name) {
                                        R.string.notes_with_labels -> labelsToken = true
                                        R.string.notes_in_folders -> pickingFolder = true
                                        else -> pickingColor = true
                                    }
                                },
                            )
                        }
                    }
                    return@LazyColumn
                }
                if (noteColors && colorToken == null) {
                    item(key = "chips") {
                        ColorFilterChips(filterChipColors, colorFilter) { colorFilter = it }
                    }
                }
                val matched = notes ?: return@LazyColumn
                val color = if (noteColors) colorToken ?: colorFilter else null
                // With the Labels token, typed text also finds notes by their label names.
                val labelMatch = { note: Note -> labelsToken && labelsMatch(noteLabels[note.id].orEmpty().map { it.name }, query) }
                val found = if (labelsToken && query.isNotBlank()) {
                    val ids = matched.mapTo(HashSet()) { it.id }
                    scope.filter { it.id in ids || labelMatch(it) }
                } else {
                    matched
                }
                val list = found.filter { note ->
                    (color == null || note.noteColor == color) &&
                        (folderToken == null || note.folderId == folderToken.id) &&
                        (!labelsToken || !noteLabels[note.id].isNullOrEmpty())
                }
                if (list.isEmpty()) {
                    item(key = "empty") {
                        Box(Modifier.fillMaxWidth().padding(top = 64.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.Center) {
                            Text(
                                if (labelsToken && query.isBlank() && color == null) {
                                    stringResource(R.string.no_notes_with_labels)
                                } else if (locked && query.isBlank() && color == null) {
                                    stringResource(R.string.no_locked_notes)
                                } else if (priority && query.isBlank() && color == null) {
                                    stringResource(R.string.no_priority_notes)
                                } else {
                                    emptyMessage(query.trim(), color)
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    return@LazyColumn
                }

                val sections = arrangeNotes(list, sort, groupByDate, System.currentTimeMillis(), ZoneId.systemDefault())
                // A lone "Notes" header above an unsectioned list says nothing.
                val showHeaders = sections.singleOrNull()?.label != SectionLabel.Notes
                sections.forEach { section ->
                    val collapsible = section.label == SectionLabel.Pinned && query.isBlank()
                    if (showHeaders) item(key = "header-${section.label}") {
                        if (collapsible) {
                            CollapsibleSectionHeader(sectionTitle(section.label), pinnedCollapsed, section.notes.size) {
                                onPinnedCollapsedChange(!pinnedCollapsed)
                            }
                        } else {
                            SectionHeader(sectionTitle(section.label))
                        }
                    }
                    if (collapsible && pinnedCollapsed) return@forEach
                    itemsIndexed(section.notes, key = { _, note -> note.id }) { i, note ->
                        NoteCard(
                            note = note,
                            date = note.sortTime(sort),
                            query = query,
                            onClick = { onOpenNote(note) },
                            onLongClick = { menuFor = note.id },
                            first = i == 0,
                            last = i == section.notes.lastIndex,
                        )
                    }
                }
            }
        }
    }

    // Looked up in the unfiltered list so the sheet stays open when a new color takes the note out of the filter.
    all?.find { it.id == menuFor }?.let { note ->
        NoteActionsSheet(
            note = note,
            onDismiss = { menuFor = null },
            onSetColor = { color -> repository.scope.launch { repository.setColor(listOf(note.id), color) } },
            onTogglePin = {
                if (!note.pinned && pinnedCollapsed) onPinnedCollapsedChange(false)
                repository.scope.launch { repository.setPinned(note.id, !note.pinned) }
            },
            onMove = { moving = note.id },
            onDelete = {
                repository.scope.launch { repository.delete(listOf(note.id)) }
                screenScope.launch {
                    val payments = kashy.paymentCount(note)
                    if (payments > 0) {
                        announce(context.resources.getQuantityString(R.plurals.note_deleted_payments, payments, payments)) {
                            repository.scope.launch { repository.restore(listOf(note.id)) }
                        }
                    }
                }
            },
            onLabels = { labelsFor = note.id },
            onToggleLock = {
                val id = note.id
                when {
                    note.locked -> {
                        repository.scope.launch { repository.unlock(listOf(id)) }
                        announce(unlockedMessage(note.folderId)) { repository.scope.launch { repository.lock(listOf(id)) } }
                    }
                    canLock -> {
                        val locking = repository.scope.async { repository.lock(listOf(id)) }
                        announce(lockedMessage) { repository.scope.launch { repository.undoLock(locking.await()) } }
                    }
                    else -> onLockNeedsPin(id)
                }
            },
            onTogglePriority = if (sync == null || note.locked) null else ({
                val set = { on: Boolean -> repository.scope.launch { repository.setPriority(note.id, on) } }
                val on = !note.priority
                set(on)
                announce(if (on) priorityAdded else priorityRemoved) { set(!on) }
            }),
        )
    }

    labelsFor?.let { noteId ->
        LabelSheet(
            labels = labels,
            selected = noteLabels[noteId].orEmpty().map { it.labelId }.toSet(),
            onToggle = { id, on -> repository.scope.launch { repository.setLabel(noteId, id, on) } },
            onCreate = { name ->
                repository.scope.launch { repository.createLabel(name)?.let { repository.setLabel(noteId, it, true) } }
            },
            onDismiss = { labelsFor = null },
        )
    }

    if (creatingLabel) {
        NewLabelDialog(labels, onDismiss = { creatingLabel = false }) { name ->
            creatingLabel = false
            repository.scope.launch { repository.createLabel(name) }
        }
    }

    moving?.let { noteId ->
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text(stringResource(R.string.move_to)) },
            text = {
                Column {
                    folders.forEach { target ->
                        Text(
                            myanmarText(folderName(target.id, target.name)),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (target.id == folderId) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = target.id != folderId) {
                                    moving = null
                                    repository.scope.launch { repository.move(listOf(noteId), target.id) }
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun colorCounts(notes: List<Note>): List<Pair<NoteColor, Int>> {
    val counts = notes.groupingBy { it.noteColor }.eachCount()
    return filterChipColors.map { it to (counts[it] ?: 0) }
}

@Composable
private fun emptyMessage(query: String, color: NoteColor?): String = when {
    color == null -> stringResource(if (query.isEmpty()) R.string.no_notes else R.string.no_results)
    query.isEmpty() -> stringResource(R.string.no_color_notes, stringResource(color.label))
    else -> stringResource(R.string.no_results_in_color, query, stringResource(color.label))
}

/** The pinned note ids the list last showed; a plain holder, since updating it must not redraw the list. */
private class PinnedSeen {
    var ids: Set<Long>? = null
}
