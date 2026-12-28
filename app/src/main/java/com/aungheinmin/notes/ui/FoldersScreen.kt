package com.aungheinmin.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.FolderSummary
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.filterChipColors
import com.aungheinmin.notes.ui.theme.ButtonBlue
import com.aungheinmin.notes.ui.theme.LocalNoteColors
import com.aungheinmin.notes.ui.theme.OnButtonBlue
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.swatch
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(
    repository: NotesRepository,
    onOpenFolder: (Long?) -> Unit,
    onOpenLocked: () -> Unit,
    onOpenColor: (NoteColor) -> Unit,
    onOpenRecentlyDeleted: () -> Unit,
    onOpenPriority: () -> Unit,
    onOpenLabels: () -> Unit,
    onNewNote: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearch: () -> Unit,
    sync: SyncUi? = null,
    /** The newer version there is to update to, if any. */
    updateVersion: String? = null,
    onUpdate: () -> Unit = {},
) {
    val folders by remember { repository.folderSummaries() }.collectAsStateWithLifecycle(emptyList())
    val total by remember { repository.noteCount() }.collectAsStateWithLifecycle(0)
    val priorityCount by remember { repository.priorityCount() }.collectAsStateWithLifecycle(0)
    val deletedCount by remember { repository.deletedCount() }.collectAsStateWithLifecycle(0)
    val labels by remember { repository.labelSummaries() }.collectAsStateWithLifecycle(emptyList())
    var creatingLabel by rememberSaveable { mutableStateOf(false) }
    val colorCounts by remember { repository.colorCounts() }.collectAsStateWithLifecycle(filterChipColors.map { it to 0 })
    val noteColors = LocalNoteColors.current

    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.folders)) },
                actions = {
                    Row(
                        Modifier
                            .padding(end = 12.dp)
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(ButtonBlue)
                            // The gear is drawn narrower than the folder, so equal boxes look off center.
                            .padding(start = 1.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { creating = true }) {
                            Icon(
                                NotesIcons.NewFolder,
                                contentDescription = stringResource(R.string.new_folder),
                                tint = OnButtonBlue,
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                NotesIcons.Settings,
                                contentDescription = stringResource(R.string.settings),
                                tint = OnButtonBlue,
                            )
                        }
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
            SearchBottomBar(query = "", onQueryChange = {}, onCompose = onNewNote, onNewLabel = { creatingLabel = true }, onSearchClick = onSearch)
        },
    ) { padding ->
        // The bottom bar floats, so the list runs on under it.
        SyncRefreshBox(sync, Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
            ) {
                val rows = 1 + folders.size
                item(key = "all") {
                    // Part of this item, since the list keeps its place when an item is added above the first one,
                    // which would leave the row out of sight.
                    if (updateVersion != null) UpdateRow(updateVersion, onUpdate)
                    FolderRow(
                        index = 0,
                        count = rows,
                        leading = { FolderIcon(NotesIcons.Folder) },
                        name = stringResource(R.string.all_notes),
                        noteCount = total,
                        onClick = { onOpenFolder(null) },
                        // Deliberately unmarked, so nobody else holding the phone can tell locked notes exist.
                        onLongClick = onOpenLocked,
                    )
                }
                itemsIndexed(folders, key = { _, folder -> folder.id }) { i, folder ->
                    FolderRow(
                        index = i + 1,
                        count = rows,
                        leading = { FolderIcon(NotesIcons.Folder) },
                        name = folderName(folder.id, folder.name),
                        noteCount = folder.noteCount,
                        onClick = { onOpenFolder(folder.id) },
                        onLongClick = { menuFor = folder.id },
                    )
                }
                // Without sync there is nothing for priority to mean.
                if (sync != null) {
                    item(key = "priority") {
                        Box(Modifier.padding(top = 20.dp)) {
                            FolderRow(
                                index = 0,
                                count = 1,
                                leading = { FolderIcon(NotesIcons.Star) },
                                name = stringResource(R.string.priority_sync),
                                noteCount = priorityCount,
                                onClick = onOpenPriority,
                            )
                        }
                    }
                }
                item(key = "labels") {
                    Box(Modifier.padding(top = 20.dp)) {
                        FolderRow(
                            index = 0,
                            count = 1,
                            leading = { FolderIcon(NotesIcons.Tag) },
                            name = stringResource(R.string.labels),
                            noteCount = labels.size,
                            onClick = onOpenLabels,
                        )
                    }
                }
                if (noteColors) {
                    item(key = "colors-header") {
                        Text(
                            stringResource(R.string.colors),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 6.dp),
                        )
                    }
                    itemsIndexed(colorCounts, key = { _, (color, _) -> "color-${color.name}" }) { i, (color, count) ->
                        FolderRow(
                            index = i,
                            count = colorCounts.size,
                            leading = { Box(Modifier.padding(5.dp).size(14.dp).clip(CircleShape).background(color.swatch)) },
                            name = stringResource(color.label),
                            noteCount = count,
                            onClick = { onOpenColor(color) },
                        )
                    }
                }
                if (deletedCount > 0) {
                    item(key = "deleted") {
                        Box(Modifier.padding(top = 20.dp)) {
                            FolderRow(
                                index = 0,
                                count = 1,
                                leading = { FolderIcon(NotesIcons.Delete) },
                                name = stringResource(R.string.recently_deleted),
                                noteCount = deletedCount,
                                onClick = onOpenRecentlyDeleted,
                            )
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        FolderNameDialog(
            title = stringResource(R.string.new_folder),
            confirmLabel = stringResource(R.string.create),
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                repository.scope.launch { repository.createFolder(name) }
            },
        )
    }

    folders.find { it.id == menuFor }?.let { folder ->
        FolderActionsSheet(
            name = folderName(folder.id, folder.name),
            onDismiss = { menuFor = null },
            onRename = { renaming = folder.id },
            onDelete = if (folder.id != DEFAULT_FOLDER_ID) ({ deleting = folder.id }) else null,
        )
    }

    folders.find { it.id == renaming }?.let { folder ->
        FolderNameDialog(
            title = stringResource(R.string.rename_folder),
            confirmLabel = stringResource(R.string.save),
            initial = folderName(folder.id, folder.name),
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                repository.scope.launch { repository.renameFolder(folder.id, name) }
            },
        )
    }

    folders.find { it.id == deleting }?.let { folder -> DeleteFolderDialog(folder, repository) { deleting = null } }

    if (creatingLabel) {
        NewLabelDialog(labels, onDismiss = { creatingLabel = false }) { name ->
            creatingLabel = false
            repository.scope.launch { repository.createLabel(name) }
        }
    }
}

@Composable
private fun UpdateRow(version: String, onClick: () -> Unit) {
    Box(Modifier.padding(bottom = 20.dp)) {
        GroupedRow(index = 0, count = 1, onClick = onClick) {
            FolderIcon(NotesIcons.Restore)
            Text(
                stringResource(R.string.update_to, version),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DeleteFolderDialog(folder: FolderSummary, repository: NotesRepository, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(myanmarText(stringResource(R.string.delete_folder_title, folder.name))) },
        text = { Text(stringResource(R.string.delete_folder_message)) },
        confirmButton = {
            TextButton(onClick = {
                onDone()
                repository.scope.launch { repository.deleteFolder(folder.id) }
            }) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun FolderRow(
    index: Int,
    count: Int,
    leading: @Composable () -> Unit,
    name: String,
    noteCount: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    GroupedRow(index = index, count = count, onClick = onClick, onLongClick = onLongClick) {
        leading()
        Text(
            myanmarText(name),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(noteCount.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(
            NotesIcons.Chevron,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun FolderIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
}
