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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.DrawingBlock
import com.aungheinmin.notes.data.EditHistory
import com.aungheinmin.notes.data.EditKind
import com.aungheinmin.notes.data.Embed
import com.aungheinmin.notes.data.InkColor
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.RichChange
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.data.RichValue
import com.aungheinmin.notes.data.TableBlock
import com.aungheinmin.notes.data.appendLine
import com.aungheinmin.notes.data.applyLineStyle
import com.aungheinmin.notes.data.applyTextColor
import com.aungheinmin.notes.data.applyTextInput
import com.aungheinmin.notes.data.calcResult
import com.aungheinmin.notes.data.linkUrl
import com.aungheinmin.notes.data.changeIndent
import com.aungheinmin.notes.data.docJsonOrNull
import com.aungheinmin.notes.data.formatState
import com.aungheinmin.notes.data.insertEmbed
import com.aungheinmin.notes.data.lineAfterEmbed
import com.aungheinmin.notes.data.loadRichDoc
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.data.parseRichDoc
import com.aungheinmin.notes.data.quantize
import com.aungheinmin.notes.data.removeEmbed
import com.aungheinmin.notes.data.replaceEmbed
import com.aungheinmin.notes.data.toJson
import com.aungheinmin.notes.data.toggleCheck
import com.aungheinmin.notes.data.toggleChecklist
import com.aungheinmin.notes.data.toggleList
import com.aungheinmin.notes.data.toggleMark
import com.aungheinmin.notes.data.toggleQuote
import com.aungheinmin.notes.ui.theme.label
import com.aungheinmin.notes.ui.theme.onTint
import com.aungheinmin.notes.ui.theme.tint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

private const val SAVE_DELAY_MS = 400L
private const val FLASH_MS = 1_100
private val TextPaddingH = 20.dp
private val TextPaddingV = 4.dp
private val CaretMargin = 56.dp
private val BlockMargin = 8.dp
private val DrawingHeight = 220.dp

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
    labelId: Long?,
    lineDividers: Boolean,
    onNoteCreated: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val draft = remember(draftKey) { repository.draft(draftKey, noteId, folderId, labelId) }
    val id by draft.id.collectAsStateWithLifecycle()
    val latestOnNoteCreated by rememberUpdatedState(onNoteCreated)
    // Collected outside composition, which stops after ON_STOP: a first insert that lands while the app is in the
    // background must still reach the saved back stack, or a restored process would insert the note again.
    LaunchedEffect(draft) { draft.id.collect { it?.let(latestOnNoteCreated) } }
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

    val drawingLabel = stringResource(R.string.drawing)
    val lastSaved = remember { arrayOfNulls<RichDoc>(1) }
    LaunchedEffect(value.doc, loaded) {
        if (!loaded) return@LaunchedEffect
        val doc = value.doc
        if (doc == lastSaved[0]) return@LaunchedEffect
        delay(SAVE_DELAY_MS)
        lastSaved[0] = doc
        val body = doc.plainText(drawingLabel)
        val json = doc.docJsonOrNull()
        // Launched outside this effect so typing again can't cancel an insert halfway and insert the note twice.
        repository.scope.launch { draft.save(body, json) }
    }

    val latestDoc by rememberUpdatedState(value.doc)
    val latestLoaded by rememberUpdatedState(loaded)
    val saveNow = {
        if (latestLoaded) {
            val doc = latestDoc
            repository.scope.launch { draft.save(doc.plainText(drawingLabel), doc.docJsonOrNull()) }
        }
    }
    // Composition stops after ON_STOP, so a debounced save still waiting then may never run, and onDispose never
    // runs when the app is swiped away from recents and its process killed.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { saveNow() }
    DisposableEffect(draft) {
        onDispose { saveNow() }
    }

    val close = {
        if (loaded) {
            val doc = value.doc
            repository.scope.launch {
                draft.close(doc.plainText(drawingLabel), doc.docJsonOrNull())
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
    // Tables and drawings are known by their ordinal among the doc's embeds, which typing elsewhere doesn't change.
    val embedLines = remember(value.doc) { value.doc.embedLines }
    fun embedAt(ordinal: Int): Embed? = value.doc.embedLines.getOrNull(ordinal)?.let { value.doc.lines[it].embed }
    var activeCell by remember { mutableStateOf<CellRef?>(null) }
    var cellFocusRequest by remember { mutableStateOf<CellRef?>(null) }
    var openDrawing by remember { mutableStateOf<Int?>(null) }
    var drawTool by rememberSaveable { mutableStateOf(DrawTool.PEN) }
    var drawColor by rememberSaveable { mutableStateOf(InkColor.INK) }
    val inTable = activeCell?.let { embedAt(it.embed) is TableBlock } == true
    val drawingOpen = openDrawing?.let { embedAt(it) is DrawingBlock } == true
    val editing = focused || panelOpen || inTable || drawingOpen
    val snackbar = remember { SnackbarHostState() }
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

    suspend fun scrollToCaret() {
        // One frame to compose the new text and one to lay it out.
        withFrameNanos {}
        withFrameNanos {}
        val l = layout ?: return
        val cursor = l.getCursorRect(value.selectionEnd.coerceIn(0, l.layoutInput.text.length))
        val margin = with(density) { CaretMargin.toPx() }
        bringIntoView.bringIntoView(Rect(cursor.left, cursor.top - margin, cursor.right, cursor.bottom + margin))
    }

    fun revealCaret() {
        scope.launch { scrollToCaret() }
    }

    // The field's own scrolling only keeps the caret's line itself in view, and not at all when the keyboard opens
    // over it, so the line being typed could sit flush against, or under, the keyboard.
    LaunchedEffect(focused, value.selectionEnd, value.doc.text, imeHeight) { if (focused) scrollToCaret() }

    fun revealLine(line: Int) {
        scope.launch {
            // The block is measured a frame after it is laid out, and its line is resized in the frame after that.
            repeat(4) { withFrameNanos {} }
            val l = layout ?: return@launch
            val doc = value.doc
            if (line > doc.lines.lastIndex || l.layoutInput.text.length != doc.text.length + 1) return@launch
            val i = l.getLineForOffset(doc.lineStart(line))
            val margin = with(density) { 24.dp.toPx() }
            bringIntoView.bringIntoView(Rect(0f, l.getLineTop(i) - margin, 1f, l.getLineBottom(i) + margin))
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

    /** Where Table and Pen insert: the caret's line, the block being worked in, or null for the end of the note. */
    fun insertionLine(): Int? {
        val lines = value.doc.embedLines
        activeCell?.let { cell -> lines.getOrNull(cell.embed)?.let { return it } }
        openDrawing?.let { d -> lines.getOrNull(d)?.let { return it } }
        return if (focused || panelOpen) value.doc.lineAt(value.selectionStart) else null
    }

    fun updateEmbed(ordinal: Int, kind: EditKind, transform: (Embed) -> Embed?) {
        val line = value.doc.embedLines.getOrNull(ordinal) ?: return
        val next = transform(value.doc.lines[line].embed ?: return) ?: return
        commit(replaceEmbed(value, line, next, kind))
    }

    fun updateTable(ordinal: Int, kind: EditKind, transform: (TableBlock) -> TableBlock) =
        updateEmbed(ordinal, kind) { (it as? TableBlock)?.let(transform) }

    fun updateDrawing(ordinal: Int, transform: (DrawingBlock) -> DrawingBlock) =
        updateEmbed(ordinal, EditKind.Other) { (it as? DrawingBlock)?.let(transform) }

    /** Closes the drawing tools; Done also takes away a drawing left empty. */
    fun finishDrawing(removeEmpty: Boolean) {
        val ordinal = openDrawing ?: return
        openDrawing = null
        if (!removeEmpty) return
        val line = value.doc.embedLines.getOrNull(ordinal) ?: return
        val drawing = value.doc.lines[line].embed as? DrawingBlock ?: return
        if (drawing.strokes.isEmpty()) commit(removeEmbed(value, line))
    }

    fun deleteEmbed(ordinal: Int, message: String) {
        val line = value.doc.embedLines.getOrNull(ordinal) ?: return
        val embed = value.doc.lines[line].embed ?: return
        if (openDrawing == ordinal) openDrawing = null
        commit(removeEmbed(value, line))
        val deleted = value.doc
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = context.getString(R.string.undo), duration = SnackbarDuration.Short)
            if (result != SnackbarResult.ActionPerformed) return@launch
            if (value.doc == deleted) {
                undo()
            } else {
                val lines = value.doc.lines.toMutableList()
                lines.add(line.coerceAtMost(lines.size), RichLine.of(embed))
                commit(RichChange(value.copy(doc = RichDoc(lines)), EditKind.Other))
            }
        }
    }

    fun insertTable() {
        val change = insertEmbed(value.doc, TableBlock.empty(), insertionLine())
        panelOpen = false
        commit(change)
        val ordinal = value.doc.embedLines.indexOf(change.lines?.first ?: return)
        cellFocusRequest = CellRef(ordinal, 0, 0)
    }

    fun insertDrawing() {
        val width = layout?.size?.width?.takeIf { it > 0 }
        val aspect = width?.let { quantize(with(density) { DrawingHeight.toPx() } / it).coerceIn(0.2f, 2f) }
            ?: DrawingBlock.DEFAULT_ASPECT
        val change = insertEmbed(value.doc, DrawingBlock(aspect = aspect), insertionLine())
        panelOpen = false
        commit(change)
        focusManager.clearFocus()
        keyboard?.hide()
        val line = change.lines?.first ?: return
        openDrawing = value.doc.embedLines.indexOf(line)
        revealLine(line)
    }

    fun openDrawingAt(ordinal: Int) {
        if (openDrawing == ordinal) return
        finishDrawing(removeEmpty = false)
        panelOpen = false
        focusManager.clearFocus()
        keyboard?.hide()
        openDrawing = ordinal
    }

    /** Moves the caret to the text line after a table, as Enter does from its last row. */
    fun leaveTable(ordinal: Int, showKeyboard: Boolean) {
        val line = value.doc.embedLines.getOrNull(ordinal) ?: return
        commit(lineAfterEmbed(value, line))
        focus.requestFocus()
        if (showKeyboard) keyboard?.show()
        revealCaret()
    }

    fun focusCell(ordinal: Int, row: Int, column: Int) {
        cellFocusRequest = CellRef(ordinal, row, column)
    }

    fun tableTab(ordinal: Int, row: Int, column: Int, back: Boolean) {
        val table = embedAt(ordinal) as? TableBlock ?: return
        val cols = table.columnCount
        val k = row * cols + column + if (back) -1 else 1
        when {
            k < 0 -> Unit
            k >= table.rowCount * cols -> {
                updateTable(ordinal, EditKind.Other) { it.insertRow(row) }
                focusCell(ordinal, row + 1, 0)
            }
            else -> focusCell(ordinal, k / cols, k % cols)
        }
    }

    fun tableDown(ordinal: Int, row: Int, column: Int) {
        val table = embedAt(ordinal) as? TableBlock ?: return
        if (row + 1 < table.rowCount) focusCell(ordinal, row + 1, column) else leaveTable(ordinal, showKeyboard = true)
    }

    fun addRow(ordinal: Int) {
        val table = embedAt(ordinal) as? TableBlock ?: return
        val cell = activeCell?.takeIf { it.embed == ordinal }
        val row = cell?.row ?: (table.rowCount - 1)
        updateTable(ordinal, EditKind.Other) { it.insertRow(row) }
        focusCell(ordinal, row + 1, cell?.column ?: 0)
    }

    fun addColumn(ordinal: Int) {
        val table = embedAt(ordinal) as? TableBlock ?: return
        val cell = activeCell?.takeIf { it.embed == ordinal }
        val column = cell?.column ?: (table.columnCount - 1)
        updateTable(ordinal, EditKind.Other) { it.insertColumn(column) }
        focusCell(ordinal, cell?.row ?: 0, column + 1)
    }

    val onFormat: () -> Unit = {
        val cell = activeCell
        if (cell != null && inTable) leaveTable(cell.embed, showKeyboard = false)
        if (editing) {
            panelOpen = true
            keyboard?.hide()
        } else {
            startAtEnd(checklist = false, openPanel = true)
        }
    }
    val onChecklist: () -> Unit = {
        val cell = activeCell
        if (cell != null && inTable) leaveTable(cell.embed, showKeyboard = true)
        if (editing) commit(toggleChecklist(value)) else startAtEnd(checklist = true, openPanel = false)
    }
    BackHandler(enabled = drawingOpen) { finishDrawing(removeEmpty = true) }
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
    val uriHandler = LocalUriHandler.current
    // Out of editing a tap on a link opens it, as in Apple Notes; while typing it places the caret like any text.
    val linksOpen by rememberUpdatedState(!editing)
    val onLinkTap by rememberUpdatedState { link: String -> runCatching { uriHandler.openUri(linkUrl(link)) } }

    val primary = MaterialTheme.colorScheme.primary
    val richColors = RichColors(
        text = textColors,
        muted = MaterialTheme.colorScheme.onSurfaceVariant,
        accent = primary,
        onAccent = MaterialTheme.colorScheme.onPrimary,
    )
    val embedHeights = remember { mutableStateMapOf<Int, Int>() }
    val embedTops = remember { HashMap<Int, Int>() }
    val fallbackHeight = with(density) { 120.dp.roundToPx() }
    val heights = embedLines.indices.map { embedHeights[it] ?: fallbackHeight }
    val transformation = remember(value.doc, richColors, density, heights) {
        RichTransformation(value.doc, richColors, density, heights)
    }
    val measurer = rememberTextMeasurer()
    val calcAnswer = remember(value, focused) {
        if (!focused || !value.collapsed) return@remember null
        val i = value.doc.lineAt(value.selectionStart)
        val line = value.doc.lines[i]
        if (line.embed != null) null else calcResult(line.text, value.selectionStart - value.doc.lineStart(i))
    }
    val ruleColor = MaterialTheme.colorScheme.outlineVariant
    val calcColor = primary.copy(alpha = 0.6f)

    val unsaved by draft.unsaved.collectAsStateWithLifecycle()
    val noteColor = note?.noteColor ?: unsaved.color
    val allLabels by remember { repository.labelSummaries() }.collectAsStateWithLifecycle(emptyList())
    val noteLabels by remember { repository.noteLabels() }.collectAsStateWithLifecycle(emptyMap())
    val labelIds = id?.let { saved -> noteLabels[saved].orEmpty().map { it.labelId }.toSet() } ?: unsaved.labels
    val labelNames = allLabels.filter { it.id in labelIds }.map { it.name }
    var labelSheet by remember { mutableStateOf(false) }
    var tagsHeight by remember { mutableIntStateOf(0) }
    var dateHeight by remember { mutableIntStateOf(0) }
    val background = MaterialTheme.colorScheme.background
    val barColor = if (noteColor == NoteColor.DEFAULT) background else noteColor.tint
    val barIcons = if (noteColor == NoteColor.DEFAULT) primary else noteColor.onTint
    val titleHint = myanmarText(stringResource(R.string.style_title))
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    var colorSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    Row {
                        IconButton(onClick = close) {
                            Icon(NotesIcons.Back, contentDescription = stringResource(R.string.back), tint = barIcons)
                        }
                        if (editing) {
                            IconButton(onClick = ::undo, enabled = canUndo) {
                                Icon(
                                    NotesIcons.Undo,
                                    contentDescription = stringResource(R.string.undo),
                                    tint = if (canUndo) barIcons else barIcons.copy(alpha = 0.38f),
                                )
                            }
                            IconButton(onClick = ::redo, enabled = canRedo) {
                                Icon(
                                    NotesIcons.Redo,
                                    contentDescription = stringResource(R.string.redo),
                                    tint = if (canRedo) barIcons else barIcons.copy(alpha = 0.38f),
                                )
                            }
                        }
                    }
                },
                actions = {
                    val current = note
                    if (current != null || id == null) {
                        val colorDescription = stringResource(R.string.note_color_named, stringResource(noteColor.label))
                        IconButton(
                            onClick = { colorSheet = true },
                            modifier = Modifier.semantics { contentDescription = colorDescription },
                        ) {
                            NoteColorDot(noteColor)
                        }
                        val labelsDescription = if (labelNames.isEmpty()) {
                            stringResource(R.string.labels)
                        } else {
                            stringResource(R.string.labels_named, labelNames.joinToString(", "))
                        }
                        IconButton(onClick = { labelSheet = true }) {
                            Icon(NotesIcons.Tag, contentDescription = labelsDescription, tint = barIcons)
                        }
                    }
                    if (!editing) {
                        if (value.doc.text.isNotBlank()) {
                            IconButton(onClick = { shareNote(context, value.doc.plainText(drawingLabel)) }) {
                                Icon(NotesIcons.Share, contentDescription = stringResource(R.string.share), tint = barIcons)
                            }
                        }
                        if (current != null) {
                            IconButton(onClick = {
                                val doc = value.doc
                                repository.scope.launch {
                                    draft.save(doc.plainText(drawingLabel), doc.docJsonOrNull())
                                    draft.id.value?.let { repository.delete(listOf(it)) }
                                    repository.releaseDraft(draftKey)
                                }
                                onClose()
                            }) {
                                Icon(NotesIcons.Delete, contentDescription = stringResource(R.string.delete), tint = barIcons)
                            }
                        }
                    } else {
                        FilledIconButton(
                            onClick = {
                                panelOpen = false
                                finishDrawing(removeEmpty = true)
                                focusManager.clearFocus()
                            },
                            modifier = Modifier.padding(horizontal = 4.dp).size(44.dp),
                        ) {
                            Icon(NotesIcons.CheckBold, contentDescription = stringResource(R.string.done), modifier = Modifier.size(22.dp))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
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
                val tagsRoom = if (labelNames.isEmpty()) 0.dp else with(density) { (tagsHeight + if (note != null) dateHeight else 0).toDp() }
                val viewport = maxHeight - tagsRoom
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    note?.let {
                        Text(
                            formatEditedAt(it.updatedAt),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().onSizeChanged { dateHeight = it.height }.padding(bottom = 8.dp),
                        )
                    }
                    if (loaded) Box(Modifier.fillMaxWidth()) {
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
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                // The Burmese UI's font would give Latin text its tall line metrics; Myanmar runs
                                // get it from the transformation instead.
                                fontFamily = FontFamily.Default,
                            ),
                            cursorBrush = SolidColor(primary),
                            visualTransformation = transformation,
                            onTextLayout = { layout = it },
                            decorationBox = { inner ->
                                // Full width on purpose: sized to its content, the box (and the rules drawn across it)
                                // shrinks to the text's width on some phones.
                                Box(Modifier.fillMaxWidth().padding(horizontal = TextPaddingH, vertical = TextPaddingV)) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .then(if (lineDividers) Modifier.heightIn(min = viewport - TextPaddingV * 2) else Modifier)
                                            .bringIntoViewRequester(bringIntoView)
                                            .drawBehind {
                                                layout?.let {
                                                    if (lineDividers) drawRuledLines(value.doc, it, ruleColor, bleed = TextPaddingH.toPx())
                                                    drawTitleHint(value.doc, it, titleHint, hintColor, measurer)
                                                    drawLineDecorations(value.doc, it, richColors, measurer, flashLines, flashAlpha.value)
                                                    calcAnswer?.let { answer ->
                                                        drawCalcHint(value.doc, it, value.selectionStart, answer, calcColor, measurer)
                                                    }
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
                                    linksOpen = { linksOpen },
                                    onLink = { onLinkTap(it) },
                                    onText = { onTextTap() },
                                )
                                .focusRequester(focus)
                                .onFocusChanged {
                                    focused = it.isFocused
                                    if (it.isFocused) finishDrawing(removeEmpty = false)
                                },
                        )
                        val laidOut = layout?.takeIf { it.layoutInput.text.length == value.doc.text.length + 1 }
                        embedLines.forEachIndexed { ordinal, line ->
                            val top = laidOut?.let { it.getLineTop(it.getLineForOffset(value.doc.lineStart(line))).roundToInt() }
                                ?: embedTops[ordinal]
                                ?: return@forEachIndexed
                            embedTops[ordinal] = top
                            key(ordinal) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .offset { IntOffset(0, TextPaddingV.roundToPx() + top) }
                                        .padding(horizontal = TextPaddingH)
                                        .onSizeChanged { embedHeights[ordinal] = it.height }
                                        // Taking the touch here keeps taps around the block out of the text beneath.
                                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                                        .padding(vertical = BlockMargin),
                                ) {
                                    when (val embed = value.doc.lines[line].embed) {
                                        is TableBlock -> TableBlockView(
                                            table = embed,
                                            active = activeCell?.embed == ordinal,
                                            focusRequest = cellFocusRequest?.takeIf { it.embed == ordinal }?.let { it.row to it.column },
                                            onFocusRequestHandled = { cellFocusRequest = null },
                                            onCellFocus = { row, column, hasFocus ->
                                                val cell = CellRef(ordinal, row, column)
                                                if (hasFocus) {
                                                    activeCell = cell
                                                    panelOpen = false
                                                    finishDrawing(removeEmpty = false)
                                                } else if (activeCell == cell) {
                                                    activeCell = null
                                                }
                                            },
                                            onCellText = { row, column, text ->
                                                updateTable(ordinal, EditKind.Typing) { it.withCell(row, column, text) }
                                            },
                                            onTab = { row, column, back -> tableTab(ordinal, row, column, back) },
                                            onDown = { row, column -> tableDown(ordinal, row, column) },
                                            onAddRow = { addRow(ordinal) },
                                            onAddColumn = { addColumn(ordinal) },
                                            onDelete = { deleteEmbed(ordinal, context.getString(R.string.table_deleted)) },
                                        )
                                        is DrawingBlock -> DrawingBlockView(
                                            drawing = embed,
                                            open = openDrawing == ordinal,
                                            tool = drawTool,
                                            color = drawColor,
                                            onOpen = { openDrawingAt(ordinal) },
                                            onStroke = { stroke -> updateDrawing(ordinal) { it.copy(strokes = it.strokes + stroke) } },
                                            onErase = { gone ->
                                                updateDrawing(ordinal) { d -> d.copy(strokes = d.strokes.filterIndexed { i, _ -> i !in gone }) }
                                            },
                                            onTool = { drawTool = it },
                                            onColor = {
                                                drawColor = it
                                                if (drawTool == DrawTool.ERASER) drawTool = DrawTool.PEN
                                            },
                                            onUndoStroke = { updateDrawing(ordinal) { it.copy(strokes = it.strokes.dropLast(1)) } },
                                            onDelete = { deleteEmbed(ordinal, context.getString(R.string.drawing_deleted)) },
                                            onDone = { finishDrawing(removeEmpty = true) },
                                        )
                                        null -> Unit
                                    }
                                }
                            }
                        }
                    }
                    // At the end of the note, like tags: they scroll with the text, and a short note leaves them at
                    // the foot of the page. The field gives up their height, so the ruled lines stop above them.
                    if (labelNames.isNotEmpty()) {
                        LabelChips(
                            names = labelNames,
                            onClick = { labelSheet = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { tagsHeight = it.height }
                                .padding(horizontal = TextPaddingH, vertical = 12.dp),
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
            } else if (loaded && !drawingOpen) {
                EditorToolbar(onFormat = onFormat, onChecklist = onChecklist, onTable = ::insertTable, onDrawing = ::insertDrawing)
            }
        }
    }

    if (labelSheet) {
        LabelSheet(
            labels = allLabels,
            selected = labelIds,
            onToggle = { label, on -> repository.scope.launch { draft.setLabel(label, on) } },
            onCreate = { name ->
                repository.scope.launch { repository.createLabel(name)?.let { draft.setLabel(it, true) } }
            },
            onDismiss = { labelSheet = false },
        )
    }

    if (colorSheet) {
        ModalBottomSheet(onDismissRequest = { colorSheet = false }) {
            Text(
                stringResource(R.string.note_color),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
            NoteColorGrid(
                selected = noteColor,
                onSelect = { color -> repository.scope.launch { draft.setColor(color) } },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            )
        }
    }
}

/**
 * An 18dp ring with a dot inside it, or an empty ring for Default. A colored note's top bar is already its color,
 * so the dot takes the bar's icon color to stay visible.
 */
@Composable
private fun NoteColorDot(color: NoteColor) {
    val ring = if (color == NoteColor.DEFAULT) MaterialTheme.colorScheme.primary.copy(alpha = 0.75f) else color.onTint
    Box(Modifier.size(18.dp).border(1.5.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (color != NoteColor.DEFAULT) Box(Modifier.size(10.dp).background(ring, CircleShape))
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
    linksOpen: () -> Boolean,
    onLink: (String) -> Unit,
    onText: () -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val result = layout() ?: return@awaitEachGesture
        val inText = down.position - Offset(TextPaddingH.toPx(), TextPaddingV.toPx())
        val line = checkboxAt(doc(), result, inText, this)
        val link = if (line == null && linksOpen()) linkAt(doc(), result, inText) else null
        if (link != null) {
            down.consume()
            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
            up.consume()
            if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onLink(link)
            return@awaitEachGesture
        }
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
