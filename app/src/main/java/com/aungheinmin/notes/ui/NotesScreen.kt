package com.aungheinmin.notes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.Note
import com.aungheinmin.notes.data.NoteSort
import com.aungheinmin.notes.data.SectionLabel
import com.aungheinmin.notes.data.arrangeNotes
import com.aungheinmin.notes.data.sortTime
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.notePreview
import com.aungheinmin.notes.data.noteTitle
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.ZoneId

/** [folderId] null shows every folder's notes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    repository: NotesRepository,
    folderId: Long?,
    sort: NoteSort,
    groupByDate: Boolean,
    onBack: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onNewNote: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val notes by remember(folderId, query) { repository.notes(folderId, query) }.collectAsStateWithLifecycle(null)
    val folder by remember(folderId) { folderId?.let(repository::folder) ?: flowOf(null) }
        .collectAsStateWithLifecycle(null)
    val folders by remember { repository.folderSummaries() }.collectAsStateWithLifecycle(emptyList())

    var menuFor by remember { mutableStateOf<Long?>(null) }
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
            val count = notes?.size ?: 0
            ListBottomBar(
                label = if (query.isBlank()) pluralStringResource(R.plurals.note_count, count, count) else "",
                onCompose = onNewNote,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "search") { SearchField(query, onQueryChange = { query = it }) }

            val list = notes ?: return@LazyColumn
            if (list.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(if (query.isBlank()) R.string.no_notes else R.string.no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                itemsIndexed(section.notes, key = { _, note -> note.id }) { i, note ->
                    Box {
                        NoteRow(
                            note = note,
                            date = note.sortTime(sort),
                            index = i,
                            count = section.notes.size,
                            onClick = { onOpenNote(note) },
                            onLongClick = { menuFor = note.id },
                            onSwipeDelete = { repository.scope.launch { repository.delete(listOf(note.id)) } },
                        )
                        NoteMenu(
                            expanded = menuFor == note.id,
                            pinned = note.pinned,
                            onDismiss = { menuFor = null },
                            onTogglePin = { repository.scope.launch { repository.setPinned(note.id, !note.pinned) } },
                            onMove = { moving = note.id },
                            onDelete = { repository.scope.launch { repository.delete(listOf(note.id)) } },
                        )
                    }
                }
            }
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
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.search)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear))
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun NoteRow(
    note: Note,
    date: Long,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeDelete: () -> Unit,
) {
    GroupedRow(index = index, count = count, onClick = onClick, onLongClick = onLongClick, onSwipeDelete = onSwipeDelete) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                noteTitle(note.body) ?: stringResource(R.string.new_note),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(formatNoteDate(date), style = MaterialTheme.typography.bodyMedium)
                Text(
                    notePreview(note.body) ?: stringResource(R.string.no_additional_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NoteMenu(
    expanded: Boolean,
    pinned: Boolean,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(if (pinned) R.string.unpin else R.string.pin)) },
            leadingIcon = { Icon(NotesIcons.PushPin, contentDescription = null) },
            onClick = { onDismiss(); onTogglePin() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.move)) },
            leadingIcon = { Icon(NotesIcons.Folder, contentDescription = null) },
            onClick = { onDismiss(); onMove() },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}
