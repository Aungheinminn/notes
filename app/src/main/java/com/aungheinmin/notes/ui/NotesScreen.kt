package com.aungheinmin.notes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.Note
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NoteSort
import com.aungheinmin.notes.data.SectionLabel
import com.aungheinmin.notes.data.arrangeNotes
import com.aungheinmin.notes.data.sortTime
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.filterChipColors
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.ui.theme.label
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.ZoneId

/** [folderId] null shows every folder's notes. [initialColor] starts the list filtered to that color. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    repository: NotesRepository,
    folderId: Long?,
    sort: NoteSort,
    groupByDate: Boolean,
    focusSearch: Boolean,
    initialColor: NoteColor?,
    onBack: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onNewNote: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    var searchFocused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (focusSearch && !searchFocused) {
            // The bottom bar is laid out by Scaffold after composition, so wait a frame for the field to attach.
            withFrameNanos {}
            searchFocus.requestFocus()
            searchFocused = true
        }
    }
    val all by remember(folderId) { repository.notes(folderId, "") }.collectAsStateWithLifecycle(null)
    val notes by remember(folderId, query) { repository.notes(folderId, query) }.collectAsStateWithLifecycle(null)
    var colorFilter by rememberSaveable { mutableStateOf(initialColor) }
    val folder by remember(folderId) { folderId?.let(repository::folder) ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)
    val folders by remember { repository.folderSummaries() }.collectAsStateWithLifecycle(emptyList())

    var menuFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var moving by rememberSaveable { mutableStateOf<Long?>(null) }

    val title = if (folderId == null) stringResource(R.string.all_notes) else folder?.name.orEmpty()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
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
            SearchBottomBar(
                query = query,
                onQueryChange = { query = it },
                onCompose = onNewNote,
                searchFocus = searchFocus,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "chips") {
                ColorFilterChips(filterChipColors(all.orEmpty(), colorFilter), colorFilter) { colorFilter = it }
            }
            val matched = notes ?: return@LazyColumn
            val list = colorFilter?.let { color -> matched.filter { it.noteColor == color } } ?: matched
            if (list.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(top = 64.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            emptyMessage(query.trim(), colorFilter),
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
                if (showHeaders) item(key = "header-${section.label}") { SectionHeader(sectionTitle(section.label)) }
                items(section.notes, key = { it.id }) { note ->
                    NoteCard(
                        note = note,
                        date = note.sortTime(sort),
                        query = query,
                        onClick = { onOpenNote(note) },
                        onLongClick = { menuFor = note.id },
                        onSwipeDelete = { repository.scope.launch { repository.delete(listOf(note.id)) } },
                    )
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
            onTogglePin = { repository.scope.launch { repository.setPinned(note.id, !note.pinned) } },
            onMove = { moving = note.id },
            onDelete = { repository.scope.launch { repository.delete(listOf(note.id)) } },
        )
    }

    moving?.let { noteId ->
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text(stringResource(R.string.move_to)) },
            text = {
                Column {
                    folders.forEach { target ->
                        Text(
                            target.name,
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

@Composable
private fun emptyMessage(query: String, color: NoteColor?): String = when {
    color == null -> stringResource(if (query.isEmpty()) R.string.no_notes else R.string.no_results)
    query.isEmpty() -> stringResource(R.string.no_color_notes, stringResource(color.label))
    else -> stringResource(R.string.no_results_in_color, query, stringResource(color.label))
}
