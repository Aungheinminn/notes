package com.aungheinmin.notes.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.EditHistory
import com.aungheinmin.notes.data.EditKind
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.RichChange
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichValue
import com.aungheinmin.notes.data.appendLine
import com.aungheinmin.notes.data.applyLineStyle
import com.aungheinmin.notes.data.applyTextColor
import com.aungheinmin.notes.data.applyTextInput
import com.aungheinmin.notes.data.changeIndent
import com.aungheinmin.notes.data.docJsonOrNull
import com.aungheinmin.notes.data.formatState
import com.aungheinmin.notes.data.loadRichDoc
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.data.parseRichDoc
import com.aungheinmin.notes.data.toJson
import com.aungheinmin.notes.data.toggleCheck
import com.aungheinmin.notes.data.toggleChecklist
import com.aungheinmin.notes.data.toggleList
import com.aungheinmin.notes.data.toggleMark
import com.aungheinmin.notes.data.toggleQuote
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.swatch
import com.aungheinmin.notes.ui.theme.tint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val SAVE_DELAY_MS = 400L
private const val FLASH_MS = 1_100
private val TextPaddingH = 20.dp
private val TextPaddingV = 4.dp

private val RichValueSaver = listSaver<RichValue, Any>(
    save = { listOf(it.doc.toJson(), it.selectionStart, it.selectionEnd) },
    restore = { RichValue(parseRichDoc(it[0] as String) ?: RichDoc.EMPTY).withSelection(it[1] as Int, it[2] as Int) },
)

/**
 * [noteId] null starts a new note in [folderId]. [draftKey] identifies this editor across recreation; see
 * [NotesRepository.draft]. [onNoteCreated] lets the caller remember the id once a new note is first saved.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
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

    var value by rememberSaveable(stateSaver = RichValueSaver) { mutableStateOf(RichValue(RichDoc.EMPTY)) }
    var field by remember { mutableStateOf(TextFieldValue(value.doc.text, TextRange(value.selectionStart, value.selectionEnd))) }
    var loaded by rememberSaveable { mutableStateOf(noteId == null) }
    LaunchedEffect(Unit) {
        if (!loaded && noteId != null) {
            val doc = repository.get(noteId)?.let { loadRichDoc(it.body, it.doc) } ?: RichDoc.EMPTY
            value = RichValue(doc)
            field = TextFieldValue(doc.text)
            loaded = true
        }
    }

    val history = remember(loaded) { EditHistory(value) }
    var historyVersion by remember { mutableIntStateOf(0) }
    val (canUndo, canRedo) = remember(history, historyVersion) { history.canUndo to history.canRedo }

    val lastSaved = remember { arrayOfNulls<RichDoc>(1) }
    LaunchedEffect(value.doc, loaded) {
        if (!loaded) return@LaunchedEffect
        val doc = value.doc
        if (doc == lastSaved[0]) return@LaunchedEffect
        delay(SAVE_DELAY_MS)
        lastSaved[0] = doc
        val body = doc.body
        val json = doc.docJsonOrNull()
        // Launched outside this effect so typing again can't cancel an insert halfway and insert the note twice.
        repository.scope.launch { draft.save(body, json) }
    }

    val latestDoc by rememberUpdatedState(value.doc)
    val latestLoaded by rememberUpdatedState(loaded)
    DisposableEffect(draft) {
        onDispose {
            if (latestLoaded) {
                val doc = latestDoc
                repository.scope.launch { draft.save(doc.body, doc.docJsonOrNull()) }
            }
        }
    }

    val close = {
        if (loaded) {
            val doc = value.doc
            repository.scope.launch {
                draft.close(doc.body, doc.docJsonOrNull())
                repository.releaseDraft(draftKey)
            }
        } else {
            repository.releaseDraft(draftKey)
        }
        onClose()
    }
    BackHandler(onBack = close)

    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    val editing = focused || panelOpen
    LaunchedEffect(Unit) {
        if (noteId == null) {
            withFrameNanos {}
            focus.requestFocus()
        }
    }

    // Dismissing the keyboard ends editing, so the tools go back to acting at the end of the note.
    val imeVisible = WindowInsets.isImeVisible
    val imeWasVisible = remember { booleanArrayOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible[0] && !imeVisible && !panelOpen) focusManager.clearFocus()
        imeWasVisible[0] = imeVisible
    }
    // Focusing the field to open the panel can bring the keyboard up after it was told to hide.
    LaunchedEffect(imeVisible, panelOpen) { if (imeVisible && panelOpen) keyboard?.hide() }
    val imeHeight = WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)
    var keyboardHeight by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(imeHeight) { if (imeHeight > keyboardHeight) keyboardHeight = imeHeight }

    BackHandler(enabled = panelOpen) {
        panelOpen = false
        focusManager.clearFocus()
    }

    val flashAlpha = remember { Animatable(0f) }
    var flashLines by remember { mutableStateOf<IntRange?>(null) }
    var flashCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(flashCount) {
        if (flashCount == 0) return@LaunchedEffect
        flashAlpha.snapTo(1f)
        flashAlpha.animateTo(0f, tween(FLASH_MS, easing = LinearOutSlowInEasing))
    }

    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val bringIntoView = remember { BringIntoViewRequester() }
    val scroll = rememberScrollState()

    fun show(next: RichValue) {
        value = next
        field = TextFieldValue(next.doc.text, TextRange(next.selectionStart, next.selectionEnd))
    }

    fun commit(change: RichChange) {
        if (change.value.doc != value.doc) {
            history.record(value, change.value, change.kind)
            historyVersion++
        }
        show(change.value)
        change.lines?.let {
            flashLines = it
            flashCount++
        }
    }

    fun revealCaret() {
        scope.launch {
            // One frame to compose the new text and one to lay it out.
            withFrameNanos {}
            withFrameNanos {}
            val l = layout ?: return@launch
            val cursor = l.getCursorRect(value.selectionEnd.coerceIn(0, l.layoutInput.text.length))
            val margin = with(density) { 24.dp.toPx() }
            bringIntoView.bringIntoView(Rect(cursor.left, cursor.top - margin, cursor.right, cursor.bottom + margin))
        }
    }

    fun undo() {
        history.undo()?.let {
            historyVersion++
            show(it)
            revealCaret()
        }
    }

    fun redo() {
        history.redo()?.let {
            historyVersion++
            show(it)
            revealCaret()
        }
    }

    /** Not editing: tools never use a caret remembered from before, they start a new line at the end. */
    fun startAtEnd(checklist: Boolean, openPanel: Boolean) {
        commit(appendLine(value.doc, checklist))
        focus.requestFocus()
        if (openPanel) {
            panelOpen = true
            keyboard?.hide()
        } else {
            keyboard?.show()
        }
        revealCaret()
    }

    val onFormat: () -> Unit = {
        if (editing) {
            panelOpen = true
            keyboard?.hide()
        } else {
            startAtEnd(checklist = false, openPanel = true)
        }
    }
    val onChecklist: () -> Unit = {
        if (editing) commit(toggleChecklist(value)) else startAtEnd(checklist = true, openPanel = false)
    }
    val closePanel: () -> Unit = {
        panelOpen = false
        if (focused) keyboard?.show() else focus.requestFocus()
    }
    val formatActions = object : FormatActions {
        override fun style(style: LineStyle) = commit(applyLineStyle(value, style))
        override fun mark(bit: Int) = commit(toggleMark(value, bit))
        override fun color(color: Int) = commit(applyTextColor(value, color))
        override fun list(kind: ListKind) = commit(toggleList(value, kind))
        override fun indent(delta: Int) = commit(changeIndent(value, delta))
        override fun quote() = commit(toggleQuote(value))
    }

    val onCheckboxTap by rememberUpdatedState { line: Int ->
        commit(RichChange(value.copy(doc = toggleCheck(value.doc, line)), EditKind.Other, line..line))
    }
    // A tap in the text while the format panel is up brings the keyboard back in its place.
    val onTextTap by rememberUpdatedState { if (panelOpen) panelOpen = false }

    val primary = MaterialTheme.colorScheme.primary
    val richColors = RichColors(
        text = textColors,
        muted = MaterialTheme.colorScheme.onSurfaceVariant,
        accent = primary,
        onAccent = MaterialTheme.colorScheme.onPrimary,
    )
    val transformation = remember(value.doc, richColors, density) { RichTransformation(value.doc, richColors, density) }
    val measurer = rememberTextMeasurer()

    val noteColor = note?.noteColor ?: NoteColor.DEFAULT
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val background = if (noteColor == NoteColor.DEFAULT) surface else lerp(surface, noteColor.tint, 0.7f)
    var colorSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    Row {
                        IconButton(onClick = close) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = primary)
                        }
                        if (editing) {
                            IconButton(onClick = ::undo, enabled = canUndo) {
                                Icon(
                                    NotesIcons.Undo,
                                    contentDescription = stringResource(R.string.undo),
                                    tint = if (canUndo) primary else primary.copy(alpha = 0.38f),
                                )
                            }
                            IconButton(onClick = ::redo, enabled = canRedo) {
                                Icon(
                                    NotesIcons.Redo,
                                    contentDescription = stringResource(R.string.redo),
                                    tint = if (canRedo) primary else primary.copy(alpha = 0.38f),
                                )
                            }
                        }
                    }
                },
                actions = {
                    val current = note
                    if (current != null) {
                        val colorDescription = stringResource(R.string.note_color_named, stringResource(noteColor.label))
                        IconButton(
                            onClick = { colorSheet = true },
                            modifier = Modifier.semantics { contentDescription = colorDescription },
                        ) {
                            NoteColorDot(noteColor)
                        }
                        IconToggleButton(
                            checked = current.pinned,
                            onCheckedChange = { pinned -> repository.scope.launch { repository.setPinned(current.id, pinned) } },
                        ) {
                            Icon(
                                if (current.pinned) NotesIcons.PushPin else NotesIcons.PushPinOutline,
                                contentDescription = stringResource(R.string.pin),
                                tint = primary,
                            )
                        }
                    }
                    if (!editing) {
                        if (value.doc.text.isNotBlank()) {
                            IconButton(onClick = { shareNote(context, value.doc.body) }) {
                                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share), tint = primary)
                            }
                        }
                        if (current != null) {
                            IconButton(onClick = {
                                val doc = value.doc
                                repository.scope.launch {
                                    draft.save(doc.body, doc.docJsonOrNull())
                                    draft.id.value?.let { repository.delete(listOf(it)) }
                                    repository.releaseDraft(draftKey)
                                }
                                onClose()
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete), tint = primary)
                            }
                        }
                    } else {
                        TextButton(onClick = {
                            panelOpen = false
                            focusManager.clearFocus()
                        }) { Text(stringResource(R.string.done)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background),
            )
        },
        containerColor = background,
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
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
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
                            value = field,
                            onValueChange = { new ->
                                val change = applyTextInput(value, new.text, new.selection.start, new.selection.end)
                                when {
                                    change == null -> {
                                        field = new
                                        value = value.withSelection(new.selection.start, new.selection.end)
                                    }
                                    // Taking the field's own value keeps the keyboard's word in progress intact.
                                    change.value.doc.text == new.text &&
                                        change.value.selectionStart == new.selection.start &&
                                        change.value.selectionEnd == new.selection.end -> {
                                        history.record(value, change.value, change.kind)
                                        historyVersion++
                                        value = change.value
                                        field = new
                                    }
                                    else -> commit(change)
                                }
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(primary),
                            visualTransformation = transformation,
                            onTextLayout = { layout = it },
                            decorationBox = { inner ->
                                Box(Modifier.padding(horizontal = TextPaddingH, vertical = TextPaddingV)) {
                                    Box(
                                        Modifier
                                            .bringIntoViewRequester(bringIntoView)
                                            .drawBehind {
                                                layout?.let {
                                                    drawLineDecorations(value.doc, it, richColors, measurer, flashLines, flashAlpha.value)
                                                }
                                            },
                                    ) { inner() }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                // Tall enough that tapping anywhere below the text still lands in the field.
                                .heightIn(min = viewport)
                                .textTaps(
                                    layout = { layout },
                                    doc = { value.doc },
                                    onCheckbox = { onCheckboxTap(it) },
                                    onText = { onTextTap() },
                                )
                                .focusRequester(focus)
                                .onFocusChanged { focused = it.isFocused },
                        )
                    }
                }
            }
            if (panelOpen) {
                FormatPanel(
                    state = remember(value) { formatState(value) },
                    actions = formatActions,
                    onClose = closePanel,
                    minHeight = if (keyboardHeight > 0) with(density) { keyboardHeight.toDp() } else 280.dp,
                )
            } else if (loaded) {
                EditorToolbar(onFormat = onFormat, onChecklist = onChecklist)
            }
        }
    }

    val current = note
    if (colorSheet && current != null) {
        ModalBottomSheet(onDismissRequest = { colorSheet = false }) {
            Text(
                stringResource(R.string.note_color),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
            NoteColorGrid(
                selected = noteColor,
                onSelect = { color -> repository.scope.launch { repository.setColor(listOf(current.id), color) } },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            )
        }
    }
}

/** An 18dp ring in the note's color with a dot inside it, or an empty ring for Default. */
@Composable
private fun NoteColorDot(color: NoteColor) {
    val ring = if (color == NoteColor.DEFAULT) MaterialTheme.colorScheme.primary.copy(alpha = 0.75f) else color.swatch
    Box(Modifier.size(18.dp).border(1.5.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (color != NoteColor.DEFAULT) Box(Modifier.size(10.dp).background(color.swatch, CircleShape))
    }
}

/**
 * Toggles a checklist box when it is tapped, and reports other short taps on the text. Runs on the Initial pass so
 * a box tap is taken before the text field moves the cursor; everything else passes through untouched.
 */
private fun Modifier.textTaps(
    layout: () -> TextLayoutResult?,
    doc: () -> RichDoc,
    onCheckbox: (line: Int) -> Unit,
    onText: () -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val result = layout() ?: return@awaitEachGesture
        val inText = down.position - Offset(TextPaddingH.toPx(), TextPaddingV.toPx())
        val line = checkboxAt(doc(), result, inText, this)
        if (line == null) {
            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
            if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onText()
            return@awaitEachGesture
        }
        down.consume()
        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
        up.consume()
        onCheckbox(line)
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
