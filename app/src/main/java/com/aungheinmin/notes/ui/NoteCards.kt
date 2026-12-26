package com.aungheinmin.notes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.Note
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.matchRanges
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.data.titleColors
import com.aungheinmin.notes.ui.theme.LocalDarkTheme
import com.aungheinmin.notes.ui.theme.LocalNoteColors
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.swatch
import kotlinx.coroutines.launch

private val CardRadius = 12.dp
// A step below the shared dark card color, so a long list reads as quieter than the folder rows.
private val NoteCardDark = Color(0xFF151517)
private val EdgeWidth = 4.dp
private val ChipShape = RoundedCornerShape(16.dp)

@Composable
private fun searchHighlight(): Color =
    Color(0xFFD0A215).copy(alpha = if (LocalDarkTheme.current) 0.38f else 0.42f)

@Composable
private fun highlighted(text: String, query: String, colors: List<Int>? = null): AnnotatedString {
    val ranges = matchRanges(text, query)
    if (ranges.isEmpty() && colors == null) return myanmarText(text)
    val style = SpanStyle(background = searchHighlight())
    val palette = textColors
    return buildAnnotatedString {
        append(text)
        colors?.forEachIndexed { i, c -> textColor(c, palette)?.let { addStyle(SpanStyle(color = it), i, i + 1) } }
        ranges.forEach { addStyle(style, it.first, it.last + 1) }
        addMyanmarFont(text)
    }
}

/**
 * One note in a list: its title and date on a neutral card edged in the note's color. [query] is highlighted in the
 * title. Cards of one section join into a single block: only the [first] rounds its top and only the [last] its
 * bottom, with a hairline between them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    note: Note,
    date: Long,
    query: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    first: Boolean = true,
    last: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val edge = if (LocalNoteColors.current) note.noteColor.swatch else null
    val start = if (edge != null) EdgeWidth + 12.dp else 14.dp
    val divider = scheme.outlineVariant.copy(alpha = 0.6f)
    Row(
        modifier
            .padding(start = 12.dp, end = 12.dp, top = if (first) 3.dp else 0.dp, bottom = if (last) 3.dp else 0.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(topEnd = if (first) CardRadius else 0.dp, bottomEnd = if (last) CardRadius else 0.dp))
            .background(if (LocalDarkTheme.current) NoteCardDark else scheme.surfaceContainer)
            .drawBehind {
                if (edge != null) drawRect(edge, size = Size(EdgeWidth.toPx(), size.height))
                if (!first) drawLine(divider, Offset(start.toPx(), 0f), Offset(size.width, 0f), Stroke.HairlineWidth)
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = start, end = 14.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val colors = remember(note.body, note.doc) { titleColors(note.body, note.doc) }
            Text(
                highlighted(noteTitle(note.body) ?: stringResource(R.string.new_note), query, colors),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (note.pinned) {
                Icon(
                    NotesIcons.PushPin,
                    contentDescription = stringResource(R.string.pinned),
                    tint = scheme.primary,
                    modifier = Modifier.padding(start = 5.dp).size(13.dp),
                )
            }
        }
        Text(
            formatNoteDate(date),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** "All colors" and then one chip per color in [colors]; [selected] null means All colors. */
@Composable
fun ColorFilterChips(colors: List<NoteColor>, selected: NoteColor?, onSelect: (NoteColor?) -> Unit) {
    val description = stringResource(R.string.filter_by_color)
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            ColorChip(stringResource(R.string.all_colors), dot = null, selected = selected == null) { onSelect(null) }
        }
        items(colors, key = { it.name }) { color ->
            ColorChip(stringResource(color.label), dot = color.swatch, selected = selected == color) { onSelect(color) }
        }
    }
}

@Composable
private fun ColorChip(label: String, dot: Color?, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val base = Modifier
        .height(32.dp)
        .clip(ChipShape)
        .background(if (selected) scheme.onSurface else scheme.surfaceContainer)
    Row(
        (if (selected) base else base.border(1.dp, scheme.outlineVariant, ChipShape))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (dot != null) Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = FontWeight.Medium,
            color = if (selected) scheme.background else scheme.onSurface,
        )
    }
}

/**
 * The long-press sheet for a note. A swatch recolors the note at once and leaves the sheet open; the other
 * actions close it first. [onTogglePriority] null hides that action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteActionsSheet(
    note: Note,
    onDismiss: () -> Unit,
    onSetColor: (NoteColor) -> Unit,
    onTogglePin: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onLabels: () -> Unit,
    onToggleLock: () -> Unit,
    onTogglePriority: (() -> Unit)? = null,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val closeThen = { action: () -> Unit ->
        scope.launch { state.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Text(
            noteTitle(note.body) ?: stringResource(R.string.new_note),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        )
        if (LocalNoteColors.current) {
            NoteColorGrid(
                selected = note.noteColor,
                onSelect = onSetColor,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        SheetItem(
            icon = if (note.pinned) NotesIcons.PushPin else NotesIcons.PushPinOutline,
            label = stringResource(if (note.pinned) R.string.unpin else R.string.pin),
        ) { closeThen(onTogglePin) }
        if (onTogglePriority != null) {
            SheetItem(
                icon = if (note.priority) NotesIcons.StarFilled else NotesIcons.Star,
                label = stringResource(if (note.priority) R.string.remove_from_priority else R.string.add_to_priority),
            ) { closeThen(onTogglePriority) }
        }
        SheetItem(NotesIcons.MoveToFolder, stringResource(R.string.move)) { closeThen(onMove) }
        SheetItem(NotesIcons.Tag, stringResource(R.string.labels)) { closeThen(onLabels) }
        SheetItem(
            icon = if (note.locked) NotesIcons.Unlock else NotesIcons.Lock,
            label = stringResource(if (note.locked) R.string.unlock else R.string.lock_note),
        ) { closeThen(onToggleLock) }
        SheetItem(NotesIcons.Delete, stringResource(R.string.delete), MaterialTheme.colorScheme.error) {
            closeThen(onDelete)
        }
        Box(Modifier.height(8.dp))
    }
}

/** The long-press sheet for a folder, laid out like [NoteActionsSheet]. [onDelete] null hides Delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderActionsSheet(
    name: String,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val closeThen = { action: () -> Unit ->
        scope.launch { state.hide() }.invokeOnCompletion {
            onDismiss()
            action()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Text(
            myanmarText(name),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        )
        SheetItem(NotesIcons.Pencil, stringResource(R.string.rename)) { closeThen(onRename) }
        if (onDelete != null) {
            SheetItem(NotesIcons.Delete, stringResource(R.string.delete_folder), MaterialTheme.colorScheme.error) {
                closeThen(onDelete)
            }
        }
        Box(Modifier.height(8.dp))
    }
}

@Composable
private fun SheetItem(icon: ImageVector, label: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}
