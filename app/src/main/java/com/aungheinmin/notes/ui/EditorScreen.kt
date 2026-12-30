package com.aungheinmin.notes.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.aungheinmin.notes.data.FindHit
import com.aungheinmin.notes.data.InkColor
import com.aungheinmin.notes.data.ItemPay
import com.aungheinmin.notes.data.Kashy
import com.aungheinmin.notes.data.KashyClient
import com.aungheinmin.notes.data.KashyException
import com.aungheinmin.notes.data.KashyState
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.NoteColor
import com.aungheinmin.notes.data.NotesRepository
import com.aungheinmin.notes.data.PaidItem
import com.aungheinmin.notes.data.Payment
import com.aungheinmin.notes.data.RichChange
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.data.RichValue
import com.aungheinmin.notes.data.TableBlock
import com.aungheinmin.notes.data.TextSize
import com.aungheinmin.notes.data.appendLine
import com.aungheinmin.notes.data.applyLineStyle
import com.aungheinmin.notes.data.applyTextColor
import com.aungheinmin.notes.data.applyTextInput
import com.aungheinmin.notes.data.calcResult
import com.aungheinmin.notes.data.cleanPaymentName
import com.aungheinmin.notes.data.itemAtCaret
import com.aungheinmin.notes.data.itemPays
import com.aungheinmin.notes.data.kashyTitle
import com.aungheinmin.notes.data.linkUrl
import com.aungheinmin.notes.data.changeIndent
import com.aungheinmin.notes.data.docJsonOrNull
import com.aungheinmin.notes.data.find
import com.aungheinmin.notes.data.formatState
import com.aungheinmin.notes.data.insertEmbed
import com.aungheinmin.notes.data.lineAfterEmbed
import com.aungheinmin.notes.data.loadRichDoc
import com.aungheinmin.notes.data.noteColor
import com.aungheinmin.notes.data.noteTitle
import com.aungheinmin.notes.data.parseRichDoc
import com.aungheinmin.notes.data.quantize
import com.aungheinmin.notes.data.removeEmbed
import com.aungheinmin.notes.data.renamePaidItem
import com.aungheinmin.notes.data.replaceEmbed
import com.aungheinmin.notes.data.tickPaidItem
import com.aungheinmin.notes.data.toJson
import com.aungheinmin.notes.data.toggleCheck
import com.aungheinmin.notes.data.toggleChecklist
import com.aungheinmin.notes.data.toggleList
import com.aungheinmin.notes.data.toggleMark
import com.aungheinmin.notes.data.toggleQuote
import com.aungheinmin.notes.data.writeBudgetLine
import com.aungheinmin.notes.ui.theme.LocalNoteColors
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

private const val SAVE_DELAY_MS = 400L
private const val FLASH_MS = 1_100
private val CaretMargin = 56.dp
// The floating toolbar's height with its margins; the note leaves this much room under its end to scroll clear of it.
private val ToolbarRoom = 58.dp
private val BudgetBarGap = 2.dp
// On a page shorter than this, as with the phone sideways and the keyboard up, the budget bar would hide the text.
private val BudgetBarMinPage = 220.dp
private val BlockMargin = 8.dp
private val DrawingHeight = 220.dp

// A new note opens with blank lines under the title, so the body can be tapped into straight away instead of
// pressing Enter first. Left untouched they are blank, so the note is still discarded as empty.
private val NewNoteDoc = RichDoc(List(4) { RichLine() })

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
    kashy: Kashy,
    draftKey: String,
    noteId: Long?,
    folderId: Long,
    labelId: Long?,
    locked: Boolean,
    priority: Boolean,
    lineDividers: Boolean,
    textSize: TextSize,
    onNoteCreated: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val draft = remember(draftKey) { repository.draft(draftKey, noteId, folderId, labelId, locked, priority) }
    val id by draft.id.collectAsStateWithLifecycle()
    val latestOnNoteCreated by rememberUpdatedState(onNoteCreated)
    // Collected outside composition, which stops after ON_STOP: a first insert that lands while the app is in the
    // background must still reach the saved back stack, or a restored process would insert the note again.
    LaunchedEffect(draft) { draft.id.collect { it?.let(latestOnNoteCreated) } }
    val note by remember(id) { id?.let(repository::note) ?: flowOf(null) }.collectAsStateWithLifecycle(null)

    var value by rememberSaveable(stateSaver = RichValueSaver) {
        mutableStateOf(RichValue(if (noteId == null) NewNoteDoc else RichDoc.EMPTY))
    }
    var loaded by rememberSaveable { mutableStateOf(noteId == null) }
    LaunchedEffect(Unit) {
        if (!loaded && noteId != null) {
            val doc = repository.get(noteId)?.let { loadRichDoc(it.body, it.doc) } ?: RichDoc.EMPTY
            value = RichValue(doc)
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

    // The title Kashy has been told, so leaving a note with the same title doesn't bother it.
    val toldTitle = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(loaded) { if (loaded && toldTitle[0] == null) toldTitle[0] = kashyTitle(value.doc.plainText(drawingLabel)) }
    val tellTitle: suspend (String) -> Unit = tell@{ body ->
        val title = kashyTitle(body)
        if (toldTitle[0] == null || title == toldTitle[0]) return@tell
        val saved = draft.id.value?.let { repository.get(it) } ?: return@tell
        toldTitle[0] = title
        kashy.retitled(saved)
    }

    val latestDoc by rememberUpdatedState(value.doc)
    val latestLoaded by rememberUpdatedState(loaded)
    val saveNow = {
        if (latestLoaded) {
            val doc = latestDoc
            repository.scope.launch {
                val body = doc.plainText(drawingLabel)
                draft.save(body, doc.docJsonOrNull())
                tellTitle(body)
            }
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
                val body = doc.plainText(drawingLabel)
                draft.close(body, doc.docJsonOrNull())
                tellTitle(body)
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
    val editor = remember { RichEditorController() }
    val focusManager = LocalFocusManager.current
    val rootView = LocalView.current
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
            editor.focus(showKeyboard = true)
        }
    }

    fun endEditing() {
        editor.hideKeyboard()
        // Table cells are platform text fields too, so whichever view has focus gives it up.
        rootView.findFocus()?.clearFocus()
        editor.clearFocus()
        focusManager.clearFocus()
    }

    // Dismissing the keyboard ends editing, so the tools go back to acting at the end of the note.
    val imeVisible = WindowInsets.isImeVisible
    val imeWasVisible = remember { booleanArrayOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible[0] && !imeVisible && !panelOpen) endEditing()
        imeWasVisible[0] = imeVisible
    }
    // Focusing the field to open the panel can bring the keyboard up after it was told to hide.
    LaunchedEffect(imeVisible, panelOpen) { if (imeVisible && panelOpen) editor.hideKeyboard() }
    val imeHeight = WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)
    var keyboardHeight by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(imeHeight) { if (imeHeight > keyboardHeight) keyboardHeight = imeHeight }

    // Editing hides the bar but not the matches: it is only off once closed, so a word can be fixed and the next found.
    var finding by rememberSaveable { mutableStateOf(false) }
    var findQuery by rememberSaveable { mutableStateOf("") }
    var findIndex by rememberSaveable { mutableIntStateOf(0) }
    var findSteps by remember { mutableIntStateOf(0) }
    var findFocus by remember { mutableStateOf(false) }
    var findFocused by remember { mutableStateOf(false) }
    val findInput = remember { PlatformTextInputController() }
    val hits = remember(value.doc, findQuery, finding) { if (finding) value.doc.find(findQuery) else emptyList() }
    val hitIndex = findIndex.coerceIn(0, maxOf(0, hits.lastIndex))
    val hit = hits.getOrNull(hitIndex)
    val findBarShown = finding && loaded && !editing
    val stopFinding = {
        findInput.clearFocus()
        finding = false
        findQuery = ""
        findIndex = 0
    }
    BackHandler(enabled = findBarShown, onBack = stopFinding)

    BackHandler(enabled = panelOpen) {
        panelOpen = false
        endEditing()
    }

    val flashAlpha = remember { Animatable(0f) }
    var flashLines by remember { mutableStateOf<IntRange?>(null) }
    var flashCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(flashCount) {
        if (flashCount == 0) return@LaunchedEffect
        flashAlpha.snapTo(1f)
        flashAlpha.animateTo(0f, tween(FLASH_MS, easing = LinearOutSlowInEasing))
    }

    var embedTops by remember { mutableStateOf<List<Int>>(emptyList()) }
    val bringIntoView = remember { BringIntoViewRequester() }
    val scroll = rememberScrollState()

    var barHeight by remember { mutableIntStateOf(0) }

    fun show(next: RichValue) {
        value = next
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
        val cursor = editor.caretRect(value.selectionEnd) ?: return
        val margin = with(density) { CaretMargin.toPx() }
        // The toolbar floats over the bottom of the note, so the caret keeps clear of it as well.
        val below = margin + if (!panelOpen && !drawingOpen) with(density) { ToolbarRoom.toPx() } + barHeight else 0f
        bringIntoView.bringIntoView(Rect(cursor.left, cursor.top - margin, cursor.right, cursor.bottom + below))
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
            val rect = editor.lineRect(line) ?: return@launch
            val margin = with(density) { 24.dp.toPx() }
            bringIntoView.bringIntoView(Rect(rect.left, rect.top - margin, rect.right, rect.bottom + margin))
        }
    }

    suspend fun scrollToHit() {
        // As for the caret, the new layout has to be there first.
        withFrameNanos {}
        withFrameNanos {}
        val rect = when (hit) {
            is FindHit.Text -> editor.rangeRect(hit.range)
            is FindHit.Cell -> {
                val table = embedAt(hit.embed) as? TableBlock
                val block = embedLines.getOrNull(hit.embed)?.let(editor::lineRect)
                if (table == null || block == null) null else {
                    val row = block.height / table.rowCount
                    Rect(block.left, block.top + row * hit.row, block.right, block.top + row * (hit.row + 1))
                }
            }
            null -> null
        } ?: return
        val margin = with(density) { CaretMargin.toPx() }
        bringIntoView.bringIntoView(Rect(rect.left, rect.top - margin, rect.right, rect.bottom + margin + with(density) { ToolbarRoom.toPx() }))
    }

    LaunchedEffect(findQuery, findSteps, finding) { if (findBarShown) scrollToHit() }
    // The keyboard coming up can cover the match. Its going away must not scroll: that is someone starting to read.
    LaunchedEffect(imeHeight) { if (findBarShown && findFocused) scrollToHit() }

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
        editor.focus(showKeyboard = !openPanel)
        if (openPanel) {
            panelOpen = true
            editor.hideKeyboard()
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
        val width = editor.textWidth
        val aspect = width?.let { quantize(with(density) { DrawingHeight.toPx() } / it).coerceIn(0.2f, 2f) }
            ?: DrawingBlock.DEFAULT_ASPECT
        val change = insertEmbed(value.doc, DrawingBlock(aspect = aspect), insertionLine())
        panelOpen = false
        commit(change)
        endEditing()
        editor.hideKeyboard()
        val line = change.lines?.first ?: return
        openDrawing = value.doc.embedLines.indexOf(line)
        revealLine(line)
    }

    fun openDrawingAt(ordinal: Int) {
        if (openDrawing == ordinal) return
        finishDrawing(removeEmpty = false)
        panelOpen = false
        endEditing()
        editor.hideKeyboard()
        openDrawing = ordinal
    }

    /** Moves the caret to the text line after a table, as Enter does from its last row. */
    fun leaveTable(ordinal: Int, showKeyboard: Boolean) {
        val line = value.doc.embedLines.getOrNull(ordinal) ?: return
        commit(lineAfterEmbed(value, line))
        editor.focus(showKeyboard)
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
            editor.hideKeyboard()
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
        if (focused) editor.showKeyboard() else editor.focus(showKeyboard = true)
    }
    val formatActions = object : FormatActions {
        override fun style(style: LineStyle) = commit(applyLineStyle(value, style))
        override fun mark(bit: Int) = commit(toggleMark(value, bit))
        override fun color(color: Int) = commit(applyTextColor(value, color))
        override fun list(kind: ListKind) = commit(toggleList(value, kind))
        override fun indent(delta: Int) = commit(changeIndent(value, delta))
        override fun quote() = commit(toggleQuote(value))
    }

    /** The keyboard's edit; returns whether the doc kept the text as typed. */
    fun onTextInput(text: String, start: Int, end: Int): Boolean {
        val change = applyTextInput(value, text, start, end)
        return when {
            change == null -> {
                value = value.withSelection(start, end)
                true
            }
            // Taking the edit as typed leaves the keyboard's word in progress alone.
            change.value.doc.text == text && change.value.selectionStart == start && change.value.selectionEnd == end -> {
                history.record(value, change.value, change.kind)
                historyVersion++
                value = change.value
                true
            }
            else -> {
                commit(change)
                change.value.doc.text == text
            }
        }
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
    val colors = MaterialTheme.colorScheme
    val lookColors = textColors
    val look = remember(colors, lookColors, lineDividers, textSize) {
        EditorLook(
            text = lookColors.map { it.toArgb() },
            muted = colors.onSurfaceVariant.toArgb(),
            accent = primary.toArgb(),
            onAccent = colors.onPrimary.toArgb(),
            rule = if (lineDividers) colors.outlineVariant.toArgb() else null,
            hint = colors.onSurfaceVariant.copy(alpha = 0.6f).toArgb(),
            calc = primary.copy(alpha = 0.6f).toArgb(),
            highlight = primary.copy(alpha = 0.3f).toArgb(),
            textScale = textSize.scale,
        )
    }
    val embedHeights = remember { mutableStateMapOf<Int, Int>() }
    val fallbackHeight = with(density) { 120.dp.roundToPx() }
    val heights = embedLines.indices.map { embedHeights[it] ?: fallbackHeight }
    val calcAnswer = remember(value, focused) {
        if (!focused || !value.collapsed) return@remember null
        val i = value.doc.lineAt(value.selectionStart)
        val line = value.doc.lines[i]
        if (line.embed != null) null else calcResult(line.text, value.selectionStart - value.doc.lineStart(i))
    }

    val unsaved by draft.unsaved.collectAsStateWithLifecycle()
    val noteColors = LocalNoteColors.current
    val noteColor = if (noteColors) note?.noteColor ?: unsaved.color else NoteColor.DEFAULT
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
    val titleHint = stringResource(R.string.style_title)
    var colorSheet by remember { mutableStateOf(false) }

    // A note first saved here has an id a moment before its row arrives, and must not lose its budget meanwhile.
    val startedHere = remember { noteId == null }
    val shownNote = note
    val canBudget = loaded && if (shownNote == null) startedHere && !locked else !shownNote.locked && shownNote.deletedAt == null
    val budget = if (canBudget) shownNote?.budget ?: unsaved.budget else 0L
    val noteUid = shownNote?.uid ?: draft.newNoteUid
    var kashyReads by remember { mutableIntStateOf(0) }
    // Collected anew on every resume, which looks for Kashy and reads the payments again.
    val kashyState by remember(noteUid, budget > 0, kashyReads) {
        if (budget > 0) kashy.state(noteUid) else flowOf<KashyState?>(null)
    }.collectAsStateWithLifecycle(null, minActiveState = Lifecycle.State.RESUMED)
    val payments = (kashyState as? KashyState.Ready)?.payments
    val pays = remember(value.doc, payments, budget > 0) {
        if (budget > 0 && payments != null) itemPays(value.doc, payments) else emptyList()
    }
    var itemTops by remember { mutableStateOf<List<ItemTop>>(emptyList()) }
    val budgetWord = stringResource(R.string.budget)
    val expenseWord = stringResource(R.string.expense)
    var budgetSheet by rememberSaveable { mutableStateOf<BudgetSheet?>(null) }
    var kashyBusy by remember { mutableStateOf(false) }
    var kashyError by remember { mutableStateOf<Int?>(null) }

    fun openSheet(sheet: BudgetSheet?) {
        kashyError = null
        budgetSheet = sheet
    }

    fun say(message: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    fun openBudget() {
        scope.launch { openSheet(if (kashy.isInstalled()) BudgetSheet.Amount else BudgetSheet.GetKashy) }
    }

    fun getKashy() {
        openSheet(null)
        runCatching { uriHandler.openUri(KashyClient.DOWNLOAD_URL) }
    }

    fun saveBudget(amount: Long) {
        openSheet(null)
        commit(writeBudgetLine(value, budgetWord, amount))
        val doc = value.doc
        repository.scope.launch {
            draft.setBudget(amount)
            draft.save(doc.plainText(drawingLabel), doc.docJsonOrNull())
        }
    }

    fun removeBudget() {
        val left = payments?.size ?: 0
        openSheet(null)
        repository.scope.launch { draft.setBudget(0) }
        say(if (left > 0) context.resources.getQuantityString(R.plurals.budget_removed_payments, left, left) else context.getString(R.string.budget_removed))
    }

    /** Without an [item], the one the caret is on, but like the other tools never a caret left from before editing ended. */
    fun addExpense(item: PaidItem? = null) =
        openSheet(newExpense(item ?: if (focused) itemAtCaret(value, payments.orEmpty()) else null))

    fun openItem(pay: ItemPay) {
        val paid = payments.orEmpty().filter { it.name == pay.name }
        when (paid.size) {
            0 -> addExpense(PaidItem(pay.line, pay.name))
            1 -> openSheet(editExpense(paid.single()))
            else -> openSheet(BudgetSheet.Payments)
        }
    }

    /** Runs [write] against Kashy for [sheet], which closes when it returns null or stays with the error it returns. */
    fun withKashy(sheet: BudgetSheet, failed: Int, write: suspend () -> Int?) {
        if (kashyBusy) return
        kashyBusy = true
        kashyError = null
        scope.launch {
            val error = try {
                write()
            } catch (e: KashyException) {
                failed
            } finally {
                kashyBusy = false
            }
            if (budgetSheet == sheet) {
                if (error == null) budgetSheet = null else kashyError = error
            } else if (error != null) {
                say(context.getString(error))
            }
        }
    }

    fun saveExpense(sheet: BudgetSheet.Expense, typedName: String, amount: Long, walletUid: String) =
        withKashy(sheet, R.string.kashy_save_failed) {
            val name = cleanPaymentName(typedName).ifEmpty { expenseWord }
            if (sheet.editing) {
                val newName = name.takeIf { typedName != sheet.name }
                val found = kashy.update(
                    sheet.uid,
                    amount = amount.takeIf { it != sheet.amount },
                    name = newName,
                    walletUid = walletUid.takeIf { it != sheet.walletUid },
                )
                if (!found) return@withKashy R.string.kashy_payment_gone
                if (newName != null) {
                    val others = payments.orEmpty().filter { it.uid != sheet.uid }
                    renamePaidItem(value, sheet.name, newName, others, budgetWord)?.let(::commit)
                }
                say(context.getString(R.string.kashy_updated))
            } else {
                kashy.add(
                    Payment(sheet.uid, name, amount, walletUid, System.currentTimeMillis()),
                    noteUid,
                    kashyTitle(value.doc.plainText(drawingLabel)),
                )
                kashy.lastWallet = walletUid
                commit(tickPaidItem(value, name, sheet.item, budgetWord))
                say(context.getString(R.string.kashy_saved))
            }
            null
        }

    fun deleteExpense(sheet: BudgetSheet.Expense) = withKashy(sheet, R.string.kashy_delete_failed) {
        // Already gone is what was asked for.
        kashy.delete(sheet.uid)
        say(context.getString(R.string.kashy_deleted))
        null
    }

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
                        if (noteColors) {
                            val colorDescription = stringResource(R.string.note_color_named, stringResource(noteColor.label))
                            IconButton(
                                onClick = { colorSheet = true },
                                modifier = Modifier.semantics { contentDescription = colorDescription },
                            ) {
                                NoteColorDot(noteColor)
                            }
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
                                    val count = kashy.paymentCount(current)
                                    if (count > 0) {
                                        val message = context.resources.getQuantityString(R.plurals.note_deleted_payments, count, count)
                                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                    }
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
                                endEditing()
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
        snackbarHost = {
            // Clear of the budget bar, which would otherwise be covered just as its amount changes.
            val modifier = if (barHeight == 0) Modifier else Modifier
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
                .padding(bottom = ToolbarRoom + with(density) { barHeight.toDp() })
            SnackbarHost(snackbar, modifier)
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
            val toolbarShown = !panelOpen && loaded && !drawingOpen
            var pageHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
            val barState = kashyState.takeIf {
                toolbarShown && !findBarShown && budget > 0 && pageHeight >= with(density) { BudgetBarMinPage.roundToPx() }
            }
            LaunchedEffect(barState == null) { if (barState == null) barHeight = 0 }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { pageHeight = it.height }) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val tagsRoom = if (labelNames.isEmpty()) 0.dp else with(density) { (tagsHeight + if (note != null) dateHeight else 0).toDp() }
                    val toolbarRoom = if (toolbarShown) ToolbarRoom + with(density) { barHeight.toDp() } else 0.dp
                    val itemRoom = if (budget > 0 && payments != null) itemPayRoom(pays, maxWidth) else 0.dp
                    val viewport = maxHeight - tagsRoom - toolbarRoom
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
                            val viewportPx = with(density) { viewport.roundToPx() }
                            AndroidView(
                                factory = { RichEditText(it).also { view -> editor.view = view } },
                                update = { view ->
                                    view.configure(look, density, heights, viewportPx, with(density) { itemRoom.roundToPx() })
                                    view.titleHint = titleHint
                                    view.calcAnswer = calcAnswer
                                    view.linksOpen = linksOpen
                                    view.flashLines = flashLines
                                    view.flashAlpha = flashAlpha.value
                                    view.found = hits.mapNotNull { (it as? FindHit.Text)?.range }
                                    view.foundCurrent = (hit as? FindHit.Text)?.range
                                    view.holdTouches = findBarShown && findFocused
                                    view.onHeldTouch = findInput::clearFocus
                                    view.onTextInput = { text, start, end -> onTextInput(text, start, end) }
                                    view.onSelection = { start, end ->
                                        if (start != value.selectionStart || end != value.selectionEnd) value = value.withSelection(start, end)
                                    }
                                    view.onCheckbox = { onCheckboxTap(it) }
                                    view.onLink = { onLinkTap(it) }
                                    view.onTextTap = { onTextTap() }
                                    view.onEmbedTops = { embedTops = it }
                                    view.onItemTops = { itemTops = it }
                                    view.setOnFocusChangeListener { _, hasFocus ->
                                        focused = hasFocus
                                        if (hasFocus) finishDrawing(removeEmpty = false)
                                    }
                                    view.show(value.doc, value.selectionStart, value.selectionEnd)
                                },
                                onRelease = { if (editor.view === it) editor.view = null },
                                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView),
                            )
                            for (pay in pays) {
                                val place = itemTops.firstOrNull { it.line == pay.line } ?: continue
                                key("item", pay.line) {
                                    ItemPayButton(
                                        pay = pay,
                                        room = itemRoom,
                                        height = with(density) { place.height.toDp() },
                                        onClick = { openItem(pay) },
                                        modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(0, place.top) },
                                    )
                                }
                            }
                            embedLines.forEachIndexed { ordinal, line ->
                                val top = embedTops.getOrNull(ordinal) ?: return@forEachIndexed
                                key(ordinal) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .offset { IntOffset(0, top) }
                                            .padding(horizontal = TextPaddingH)
                                            .onSizeChanged { embedHeights[ordinal] = it.height }
                                            // Taking the touch here keeps taps around the block out of the text beneath.
                                            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                                            .padding(vertical = BlockMargin),
                                    ) {
                                        when (val embed = value.doc.lines[line].embed) {
                                            is TableBlock -> TableBlockView(
                                                table = embed,
                                                textScale = textSize.scale,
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
                                                found = hits.filterIsInstance<FindHit.Cell>().filter { it.embed == ordinal }
                                                    .associate { (it.row to it.column) to (it == hit) },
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
                        Spacer(Modifier.height(toolbarRoom))
                    }
                }
                if (findBarShown) {
                    FindBar(
                        query = findQuery,
                        onQuery = {
                            findQuery = it
                            findIndex = 0
                        },
                        current = hitIndex,
                        count = hits.size,
                        onStep = { by ->
                            findIndex = (hitIndex + by).mod(hits.size)
                            findSteps++
                        },
                        onClose = stopFinding,
                        controller = findInput,
                        focus = findFocus,
                        onFocused = { findFocus = false },
                        onFocusChange = { findFocused = it },
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                } else if (toolbarShown) {
                    EditorToolbar(
                        onFormat = onFormat,
                        onChecklist = onChecklist,
                        onTable = ::insertTable,
                        onDrawing = ::insertDrawing,
                        // Out of typing the tools take less of the page.
                        compact = !imeVisible,
                        onBudget = if (canBudget) ::openBudget else null,
                        budgetOn = budget > 0,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                    if (!editing && !finding && value.doc.text.isNotBlank()) {
                        FindButton(
                            onClick = {
                                finding = true
                                findFocus = true
                            },
                            modifier = Modifier.align(Alignment.BottomEnd),
                        )
                    }
                }
                if (barState != null) {
                    BudgetBar(
                        budget = budget,
                        state = barState,
                        onPayments = { openSheet(BudgetSheet.Payments) },
                        onExpense = { addExpense() },
                        onGetKashy = ::getKashy,
                        onRetry = { kashyReads++ },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = ToolbarRoom)
                            .onSizeChanged { barHeight = it.height }
                            .padding(bottom = BudgetBarGap),
                    )
                }
            }
            if (panelOpen) {
                FormatPanel(
                    state = remember(value) { formatState(value) },
                    actions = formatActions,
                    onClose = closePanel,
                    minHeight = if (keyboardHeight > 0) with(density) { keyboardHeight.toDp() } else 280.dp,
                )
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

    if (canBudget) when (val sheet = budgetSheet) {
        null -> Unit
        BudgetSheet.Amount -> BudgetAmountSheet(budget, ::saveBudget, ::removeBudget, onDismiss = { openSheet(null) })
        BudgetSheet.GetKashy -> GetKashySheet(::getKashy, onDismiss = { openSheet(null) })
        BudgetSheet.Payments -> PaymentsSheet(
            budget = budget,
            payments = payments,
            onOpen = { openSheet(editExpense(it)) },
            onAdd = { addExpense() },
            onRetry = { kashyReads++ },
            onDismiss = { openSheet(null) },
        )
        is BudgetSheet.Expense -> ExpenseSheet(
            expense = sheet,
            loadWallets = kashy::wallets,
            lastWallet = kashy.lastWallet,
            busy = kashyBusy,
            error = kashyError,
            onSave = { name, amount, wallet -> saveExpense(sheet, name, amount, wallet) },
            onDelete = { deleteExpense(sheet) },
            onDismiss = { openSheet(null) },
        )
    }

    if (colorSheet && noteColors) {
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
