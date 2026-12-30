package com.aungheinmin.notes.ui

import com.aungheinmin.notes.ui.theme.LocalDarkTheme
import androidx.compose.ui.draw.shadow
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.border
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.DEFAULT_FOLDER_ID
import com.aungheinmin.notes.data.DEFAULT_FOLDER_NAME
import com.aungheinmin.notes.data.NoteDate
import com.aungheinmin.notes.data.SectionLabel
import com.aungheinmin.notes.data.noteDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as DateTextStyle

private val GroupRadius = 12.dp
private val BottomControlSize = 44.dp

private fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) GroupRadius else 0.dp
    val bottom = if (index == count - 1) GroupRadius else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * One row of a rounded card that spans [count] consecutive list items, like an iOS inset grouped list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupedRow(
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .clip(groupShape(index, count)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        if (index < count - 1) {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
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

/** A section header that hides its section on a tap, such as Pinned; [count] shows while it is collapsed. */
@Composable
fun CollapsibleSectionHeader(text: String, collapsed: Boolean, count: Int, onToggle: () -> Unit) {
    val state = stringResource(if (collapsed) R.string.section_collapsed else R.string.section_expanded)
    val angle by animateFloatAsState(if (collapsed) 0f else 90f, label = "chevron")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (collapsed) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        Icon(
            NotesIcons.Chevron,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp).rotate(angle),
        )
    }
}

/**
 * The bottom toolbar on list screens: a search pill, and a round button that makes a note on a tap and offers New
 * note and New label on a hold. The search pill is
 * a live field, or, with [onSearchClick], a button that opens search elsewhere. While search is in use the field
 * takes the whole bar with a close button; closing clears it and brings the actions back. It rides above the
 * keyboard while typing. A [token] is a filter picked from search suggestions, shown in the field before the text;
 * backspace in an empty field calls [onTokenBackspace]. [stepActive] keeps search open while a suggestion step is
 * showing with nothing typed and the field unfocused. Closing calls [onClose] after clearing the text.
 */
@Composable
fun SearchBottomBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onCompose: () -> Unit,
    onNewLabel: () -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: (() -> Unit)? = null,
    searchController: PlatformTextInputController? = remember { PlatformTextInputController() },
    token: SearchToken? = null,
    onClearToken: () -> Unit = {},
    onTokenBackspace: () -> Unit = onClearToken,
    stepActive: Boolean = false,
    onClose: () -> Unit = {},
    onSearchingChange: (Boolean) -> Unit = {},
    /** On the Labels screen a tap on the round button makes a label instead of a note. */
    labelFirst: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val searching = onSearchClick == null && (focused || query.isNotEmpty() || token != null || stepActive)
    LaunchedEffect(searching) { onSearchingChange(searching) }
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The two pills share one height so they line up as a pair.
        val pill = Modifier
            .weight(1f)
            .height(BottomControlSize)
            .floatingPill()
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), CircleShape)
        if (onSearchClick != null) {
            Row(
                pill.clickable(onClick = onSearchClick).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchPlaceholder()
            }
        } else {
            Row(
                pill.padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchIcon()
                if (token != null) SearchTokenChip(token, onClearToken)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty() && token == null) {
                        Text(
                            stringResource(R.string.search),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    PlatformTextInput(
                        value = query,
                        onValueChange = onQueryChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorColor = MaterialTheme.colorScheme.primary,
                        imeAction = EditorInfo.IME_ACTION_SEARCH,
                        onImeAction = { searchController?.clearFocus() },
                        onFocusChange = { focused = it },
                        onEmptyBackspace = if (token != null) onTokenBackspace else null,
                        controller = searchController,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searching) {
                    IconButton(
                        onClick = {
                            onQueryChange("")
                            onClose()
                            searchController?.clearFocus()
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            NotesIcons.Close,
                            contentDescription = stringResource(R.string.close_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = !searching,
            enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start),
        ) {
            NewMenuButton(
                size = BottomControlSize,
                onNewNote = onCompose,
                onNewLabel = onNewLabel,
                labelFirst = labelFirst,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** A pill floating over a list or note that scrolls on under it: a shadow, and white over a light page. */
@Composable
fun Modifier.floatingPill(shape: Shape = CircleShape): Modifier = this
    .shadow(6.dp, shape)
    .background(
        // Dark mode needs a step lighter than the page to stand off it.
        if (LocalDarkTheme.current) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest,
        shape,
    )
    .clip(shape)

/** A filter shown inside the search field: an [icon], or a [dot] of a note color, then [text]. */
class SearchToken(val text: String, val dot: Color? = null, val icon: ImageVector = NotesIcons.Tag)

@Composable
private fun SearchTokenChip(token: SearchToken, onClear: () -> Unit) {
    val description = stringResource(R.string.remove_search_filter, token.text)
    Row(
        Modifier
            .padding(end = 6.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClear)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (token.dot != null) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(token.dot))
        } else {
            Icon(token.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
        }
        Text(
            myanmarText(token.text),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // A long folder name must leave room to type.
            modifier = Modifier.widthIn(max = 120.dp),
        )
        Icon(NotesIcons.Close, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun SearchIcon() {
    Icon(
        NotesIcons.Search,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(end = 8.dp).size(24.dp),
    )
}

@Composable
private fun SearchPlaceholder() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchIcon()
        Text(
            stringResource(R.string.search),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    placeholder: String = stringResource(R.string.folder_name),
    /** A reason the name can't be used, shown under the field, or null when it's fine. */
    error: (String) -> String? = { null },
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val problem = name.trim().takeIf { it.isNotEmpty() }?.let(error)
    val input = remember { PlatformTextInputController() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The dialog's window attaches the field after the first frame.
        withFrameNanos {}
        input.focus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                val colors = MaterialTheme.colorScheme
                val edge = when {
                    problem != null -> colors.error
                    focused -> colors.primary
                    else -> colors.outline
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .border(if (focused || problem != null) 2.dp else 1.dp, edge, RoundedCornerShape(8.dp))
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    }
                    PlatformTextInput(
                        value = name,
                        onValueChange = { name = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorColor = if (problem != null) colors.error else colors.primary,
                        onImeAction = { if (name.isNotBlank() && problem == null) onConfirm(name) },
                        onFocusChange = { focused = it },
                        controller = input,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (problem != null) {
                    Text(
                        myanmarText(problem),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank() && problem == null) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** The default folder is stored as "Notes" in English; it's shown in the app's language until it's renamed. */
@Composable
fun folderName(id: Long, name: String): String =
    if (id == DEFAULT_FOLDER_ID && name == DEFAULT_FOLDER_NAME) stringResource(R.string.notes) else name
