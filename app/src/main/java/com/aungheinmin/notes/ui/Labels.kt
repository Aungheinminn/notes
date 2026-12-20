package com.aungheinmin.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.LabelSummary
import com.aungheinmin.notes.data.NotesRepository
import kotlinx.coroutines.launch

/** "There's already a label called …" when another label has [name], ignoring case. */
@Composable
fun labelNameError(labels: List<LabelSummary>, except: Long = 0): (String) -> String? {
    val names = labels.filter { it.id != except }.map { it.name.lowercase() }.toSet()
    val context = LocalContext.current
    return { name -> if (name.trim().lowercase() in names) context.getString(R.string.label_exists, name.trim()) else null }
}

/** Every label, with folder-style rows. Each opens its notes; long-press renames or deletes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelsScreen(
    repository: NotesRepository,
    onBack: () -> Unit,
    onOpenLabel: (Long) -> Unit,
    onNewNote: () -> Unit,
    onSearch: () -> Unit,
) {
    val labels by remember { repository.labelSummaries() }.collectAsStateWithLifecycle(emptyList())
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.labels)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(NotesIcons.Back, contentDescription = stringResource(R.string.back), tint = MaterialTheme.colorScheme.primary)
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
                query = "",
                onQueryChange = {},
                onCompose = onNewNote,
                onNewLabel = { creating = true },
                onSearchClick = onSearch,
                labelFirst = true,
            )
        },
    ) { padding ->
        // The bottom bar floats, so the list runs on under it.
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
        ) {
            if (labels.isEmpty()) {
                item(key = "empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 64.dp, start = 32.dp, end = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.no_labels_yet),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = { creating = true }, modifier = Modifier.padding(top = 8.dp)) {
                            Icon(NotesIcons.TagPlus, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                            Text(stringResource(R.string.new_label_row))
                        }
                    }
                }
            }
            itemsIndexed(labels, key = { _, label -> label.id }) { i, label ->
                Box {
                    FolderRow(
                        index = i,
                        count = labels.size,
                        leading = { FolderIcon(NotesIcons.Tag) },
                        name = label.name,
                        noteCount = label.noteCount,
                        onClick = { onOpenLabel(label.id) },
                        onLongClick = { menuFor = label.id },
                    )
                    DropdownMenu(expanded = menuFor == label.id, onDismissRequest = { menuFor = null }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = {
                                menuFor = null
                                renaming = label.id
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuFor = null
                                deleting = label.id
                            },
                        )
                    }
                }
            }
        }
    }

    if (creating) {
        NewLabelDialog(labels, onDismiss = { creating = false }) { name ->
            creating = false
            repository.scope.launch { repository.createLabel(name) }
        }
    }
    renaming?.let { id ->
        labels.find { it.id == id }?.let { label ->
            FolderNameDialog(
                title = stringResource(R.string.rename_label),
                confirmLabel = stringResource(R.string.save),
                initial = label.name,
                placeholder = stringResource(R.string.label_name),
                error = labelNameError(labels, except = id),
                onDismiss = { renaming = null },
            ) { name ->
                renaming = null
                repository.scope.launch { repository.renameLabel(id, name) }
            }
        }
    }
    deleting?.let { id ->
        labels.find { it.id == id }?.let { label ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(myanmarText(stringResource(R.string.delete_folder_title, label.name))) },
                text = { Text(stringResource(R.string.delete_label_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        deleting = null
                        repository.scope.launch { repository.deleteLabel(id) }
                    }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

@Composable
fun NewLabelDialog(labels: List<LabelSummary>, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    FolderNameDialog(
        title = stringResource(R.string.new_label),
        confirmLabel = stringResource(R.string.create),
        placeholder = stringResource(R.string.label_name),
        error = labelNameError(labels),
        onDismiss = onDismiss,
        onConfirm = onCreate,
    )
}

/**
 * Every label with a tick on the ones in [selected]. Tapping toggles and the sheet stays open; New label makes one
 * and hands its name to [onCreate], which also puts it on the note.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelSheet(
    labels: List<LabelSummary>,
    selected: Set<Long>,
    onToggle: (labelId: Long, on: Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Text(
            stringResource(R.string.labels),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        if (labels.isEmpty()) {
            Text(
                stringResource(R.string.no_labels_yet),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        labels.forEach { label ->
            val on = label.id in selected
            SheetRow(onClick = { onToggle(label.id, !on) }) {
                Icon(NotesIcons.Tag, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text(
                    myanmarText(label.name),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (on) Icon(NotesIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SheetRow(onClick = { creating = true }) {
            Icon(NotesIcons.Plus, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.new_label_row), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box(Modifier.height(8.dp))
    }
    if (creating) {
        NewLabelDialog(labels, onDismiss = { creating = false }) { name ->
            creating = false
            onCreate(name)
        }
    }
}

@Composable
private fun SheetRow(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

/**
 * A note's labels as small pills, sized as in the mockup; tapping any of them calls [onClick]. Sized in dp, text
 * included, so a large system font size doesn't blow them up.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelChips(names: List<String>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val textSize = with(LocalDensity.current) { 12.dp.toSp() }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach { name ->
            Row(
                Modifier
                    .height(22.dp)
                    .widthIn(max = 160.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(NotesIcons.Tag, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                Text(
                    myanmarText(name),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = textSize, lineHeight = textSize, fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}
