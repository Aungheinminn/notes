package com.aungheinmin.notes.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.CHECKED_PREFIX
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.TextEdit
import com.aungheinmin.notes.data.UNCHECKED_PREFIX
import com.aungheinmin.notes.data.continueList
import com.aungheinmin.notes.data.lineEndAt
import com.aungheinmin.notes.data.lineStartAt
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.data.toggleCheckAt
import com.aungheinmin.notes.data.toggleChecklist
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val SAVE_DELAY_MS = 400L

/**
 * [noteId] null starts a new note in [folderId]. [draftKey] identifies this editor across recreation; see
 * [NotesRepository.draft]. [onNoteCreated] lets the caller remember the id once a new note is first saved.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    repository: NotesRepository,
    draftKey: String,
    noteId: Long?,
    folderId: Long,
    onNoteCreated: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val draft = remember(draftKey) { repository.draft(draftKey, noteId, folderId) }
    val id by draft.id.collectAsStateWithLifecycle()
    LaunchedEffect(id) { id?.let(onNoteCreated) }
    val note by remember(id) { id?.let(repository::note) ?: flowOf(null) }.collectAsStateWithLifecycle(null)

    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var loaded by rememberSaveable { mutableStateOf(noteId == null) }
    LaunchedEffect(Unit) {
        if (!loaded && noteId != null) {
            text = TextFieldValue(repository.get(noteId)?.body.orEmpty())
            loaded = true
        }
    }

    LaunchedEffect(text.text, loaded) {
        if (!loaded) return@LaunchedEffect
        delay(SAVE_DELAY_MS)
        val body = text.text
        // Launched outside this effect so typing again can't cancel an insert halfway and insert the note twice.
        repository.scope.launch { draft.save(body) }
    }

    val latestText by rememberUpdatedState(text.text)
    val latestLoaded by rememberUpdatedState(loaded)
    DisposableEffect(draft) {
        onDispose { if (latestLoaded) repository.scope.launch { draft.save(latestText) } }
    }

    val close = {
        if (loaded) {
            val body = text.text
            repository.scope.launch {
                draft.close(body)
                repository.releaseDraft(draftKey)
            }
        } else {
            repository.releaseDraft(draftKey)
        }
        onClose()
    }
    BackHandler(onBack = close)

    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (noteId == null) {
            withFrameNanos {}
            focus.requestFocus()
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val styling = NoteStyling(
        title = SpanStyle(fontSize = MaterialTheme.typography.headlineSmall.fontSize, fontWeight = FontWeight.Bold),
        box = SpanStyle(color = primary, fontSize = 1.2.em),
        checked = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough),
    )
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = primary)
                    }
                },
                actions = {
                    val current = note
                    if (current != null) {
                        IconButton(onClick = { repository.scope.launch { repository.setPinned(current.id, !current.pinned) } }) {
                            Icon(
                                NotesIcons.PushPin,
                                contentDescription = stringResource(if (current.pinned) R.string.unpin else R.string.pin),
                                tint = if (current.pinned) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (text.text.isNotBlank()) {
                        IconButton(onClick = { shareNote(context, text.text) }) {
                            Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share), tint = primary)
                        }
                    }
                    if (current != null) {
                        IconButton(onClick = {
                            val body = text.text
                            repository.scope.launch {
                                draft.save(body)
                                draft.id.value?.let { repository.delete(listOf(it)) }
                                repository.releaseDraft(draftKey)
                            }
                            onClose()
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete), tint = primary)
                        }
                    }
                    if (editing) {
                        TextButton(onClick = { focusManager.clearFocus() }) { Text(stringResource(R.string.done)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                // Scaffold's padding already covers the navigation bar, so only the rest of the keyboard is added.
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewport = maxHeight
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    note?.let {
                        Text(
                            formatEditedAt(it.updatedAt),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        )
                    }
                    if (loaded) {
                        BasicTextField(
                            value = text,
                            onValueChange = { new ->
                                val continued = continueList(text.text, TextEdit(new.text, new.selection.start, new.selection.end))
                                text = continued?.let { TextFieldValue(it.text, TextRange(it.selectionStart)) } ?: new
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(primary),
                            visualTransformation = styling,
                            onTextLayout = { layout = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                // Tall enough that tapping anywhere below the text still lands in the field.
                                .heightIn(min = viewport)
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                .checkboxTaps(layout = { layout }, text = { text.text }) { lineStart ->
                                    text = text.copy(text = toggleCheckAt(text.text, lineStart))
                                }
                                .focusRequester(focus)
                                .onFocusChanged { editing = it.isFocused },
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                IconButton(
                    enabled = loaded,
                    onClick = {
                        val edit = toggleChecklist(TextEdit(text.text, text.selection.start, text.selection.end))
                        text = TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd))
                        focus.requestFocus()
                    },
                ) {
                    Icon(NotesIcons.Checklist, contentDescription = stringResource(R.string.checklist), tint = primary)
                }
            }
        }
    }
}

/**
 * Toggles a checklist box when it is tapped. Runs on the Initial pass so the tap is taken before the text field
 * moves the cursor; taps anywhere else pass through untouched.
 */
private fun Modifier.checkboxTaps(
    layout: () -> TextLayoutResult?,
    text: () -> String,
    onToggle: (lineStart: Int) -> Unit,
): Modifier = pointerInput(Unit) {
    val slop = 12.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val result = layout() ?: return@awaitEachGesture
        val body = text()
        if (body.isEmpty()) return@awaitEachGesture
        val start = lineStartAt(body, result.getOffsetForPosition(down.position))
        if (!body.startsWith(UNCHECKED_PREFIX, start) && !body.startsWith(CHECKED_PREFIX, start)) return@awaitEachGesture
        val box = result.getBoundingBox(start)
        val line = result.getLineForOffset(start)
        val hit = down.position.x <= box.right + slop &&
            down.position.y >= result.getLineTop(line) &&
            down.position.y <= result.getLineBottom(line)
        if (!hit) return@awaitEachGesture
        down.consume()
        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
        up.consume()
        onToggle(start)
    }
}

private fun shareNote(context: Context, body: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
    noteTitle(body)?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
private fun formatEditedAt(millis: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
}

/**
 * Shows the first line as a bold title and draws checklist boxes in the accent color, with checked items struck
 * through. Only styles are added, so offsets map one to one and nothing is stored but plain text.
 */
private data class NoteStyling(
    private val title: SpanStyle,
    private val box: SpanStyle,
    private val checked: SpanStyle,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val styled = AnnotatedString.Builder(text).apply {
            val titleEnd = lineEndAt(s, 0)
            if (titleEnd > 0) addStyle(title, 0, titleEnd)
            var start = 0
            while (start <= s.length) {
                val end = lineEndAt(s, start)
                val isChecked = s.startsWith(CHECKED_PREFIX, start)
                if (isChecked || s.startsWith(UNCHECKED_PREFIX, start)) {
                    addStyle(box, start, start + 1)
                    if (isChecked && end > start + CHECKED_PREFIX.length) addStyle(checked, start + CHECKED_PREFIX.length, end)
                }
                start = end + 1
            }
        }.toAnnotatedString()
        return TransformedText(styled, OffsetMapping.Identity)
    }
}
