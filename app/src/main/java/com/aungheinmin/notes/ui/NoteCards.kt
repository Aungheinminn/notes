package com.aungheinmin.notes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import com.aungheinmin.notes.data.cardPreview
import com.aungheinmin.notes.data.matchRanges
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.ui.theme.LocalDarkTheme
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.swatch
import com.aungheinmin.notes.ui.theme.onTint
import com.aungheinmin.notes.ui.theme.tint
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(16.dp)
private val ChipShape = RoundedCornerShape(16.dp)

@Composable
private fun searchHighlight(): Color =
    Color(0xFFD0A215).copy(alpha = if (LocalDarkTheme.current) 0.38f else 0.42f)

@Composable
private fun highlighted(text: String, query: String): AnnotatedString {
    val ranges = matchRanges(text, query)
    if (ranges.isEmpty()) return myanmarText(text)
    val style = SpanStyle(background = searchHighlight())
    return buildAnnotatedString {
        append(text)
        ranges.forEach { addStyle(style, it.first, it.last + 1) }
        addMyanmarFont(text)
    }
}

/** One note in a list, as a card in its color's tint. [query] is highlighted wherever it appears. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    note: Note,
    date: Long,
    query: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    labels: List<String> = emptyList(),
    /** Whether [query] is also highlighted in the label names, when the search matched them. */
    highlightLabels: Boolean = false,
) {
    val tint = note.noteColor.tint
    val onCard = note.noteColor.onTint
    Box(modifier.padding(horizontal = 12.dp, vertical = 4.dp).clip(CardShape)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(tint)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    highlighted(noteTitle(note.body) ?: stringResource(R.string.new_note), query),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    fontWeight = FontWeight.Bold,
                    color = onCard,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (note.pinned) {
                    Icon(
                        NotesIcons.PushPin,
                        contentDescription = stringResource(R.string.pinned),
                        tint = if (note.noteColor == NoteColor.DEFAULT) MaterialTheme.colorScheme.primary else onCard,
                        modifier = Modifier.padding(start = 5.dp).size(13.dp),
                    )
                }
            }
            Text(
                highlighted(cardPreview(note.body, query) ?: stringResource(R.string.no_additional_text), query),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = lerp(tint, onCard, 0.62f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = lerp(tint, onCard, 0.52f)
            val metaStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formatNoteDate(date), style = metaStyle, color = meta)
                if (labels.isNotEmpty()) {
                    Icon(NotesIcons.Tag, contentDescription = null, tint = meta, modifier = Modifier.padding(start = 10.dp, end = 4.dp).size(11.dp))
                    Text(
                        labels.joinToString(", ").let { if (highlightLabels) highlighted(it, query) else myanmarText(it) },
                        style = metaStyle,
                        color = meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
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
 * actions close it first.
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
        NoteColorGrid(
            selected = note.noteColor,
            onSelect = onSetColor,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SheetItem(
            icon = if (note.pinned) NotesIcons.PushPin else NotesIcons.PushPinOutline,
            label = stringResource(if (note.pinned) R.string.unpin else R.string.pin),
        ) { closeThen(onTogglePin) }
        SheetItem(NotesIcons.MoveToFolder, stringResource(R.string.move)) { closeThen(onMove) }
        SheetItem(NotesIcons.Tag, stringResource(R.string.labels)) { closeThen(onLabels) }
        SheetItem(NotesIcons.Delete, stringResource(R.string.delete), MaterialTheme.colorScheme.error) {
            closeThen(onDelete)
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
