package com.aungheinmin.notes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.NoteDate
import com.aungheinmin.notes.data.SectionLabel
import com.aungheinmin.notes.data.noteDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as DateTextStyle

private val GroupRadius = 12.dp

private fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) GroupRadius else 0.dp
    val bottom = if (index == count - 1) GroupRadius else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * One row of a rounded card that spans [count] consecutive list items, like an iOS inset grouped list.
 * [onSwipeDelete] lets the row be swiped from the end to delete it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupedRow(
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onSwipeDelete: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .clip(groupShape(index, count)),
    ) {
        val row = @Composable {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
        if (onSwipeDelete != null) SwipeToDelete(onSwipeDelete) { row() } else row()
        if (index < count - 1) {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val latestOnDelete by rememberUpdatedState(onDelete)
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) latestOnDelete()
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.error)
                    .padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.onError,
                )
            }
        },
    ) {
        content()
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** The bottom toolbar on list screens: a count in the middle and the compose button on the right. */
@Composable
fun ListBottomBar(
    label: String,
    onCompose: (() -> Unit)?,
    leading: (@Composable () -> Unit)? = null,
) {
    BottomAppBar(containerColor = MaterialTheme.colorScheme.background) {
        if (leading != null) leading() else Spacer(Modifier.size(48.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        if (onCompose != null) {
            IconButton(onClick = onCompose) {
                Icon(NotesIcons.Compose, contentDescription = stringResource(R.string.new_note), tint = MaterialTheme.colorScheme.primary)
            }
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable
fun sectionTitle(label: SectionLabel): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (label) {
        SectionLabel.Pinned -> stringResource(R.string.pinned)
        SectionLabel.Notes -> stringResource(R.string.notes)
        SectionLabel.Today -> stringResource(R.string.today)
        SectionLabel.Yesterday -> stringResource(R.string.yesterday)
        SectionLabel.Previous7Days -> stringResource(R.string.previous_7_days)
        SectionLabel.Previous30Days -> stringResource(R.string.previous_30_days)
        is SectionLabel.Month -> DateTimeFormatter.ofPattern("LLLL", locale).format(label.month)
        is SectionLabel.Year -> label.year.toString()
    }
}

@Composable
fun formatNoteDate(millis: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (val date = noteDate(millis, System.currentTimeMillis(), ZoneId.systemDefault())) {
        is NoteDate.Time -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(date.time)
        NoteDate.Yesterday -> stringResource(R.string.yesterday)
        is NoteDate.Weekday -> date.day.getDisplayName(DateTextStyle.FULL, locale)
        is NoteDate.Date -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(date.date)
    }
}

@Composable
fun FolderNameDialog(
    title: String,
    confirmLabel: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.folder_name)) },
                singleLine = true,
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
