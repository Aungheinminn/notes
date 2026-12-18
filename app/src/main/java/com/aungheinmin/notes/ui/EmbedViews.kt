package com.aungheinmin.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as StrokeStyle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.DrawingBlock
import com.aungheinmin.notes.data.InkColor
import com.aungheinmin.notes.data.Stroke
import com.aungheinmin.notes.data.StrokeTool
import com.aungheinmin.notes.data.TableBlock
import com.aungheinmin.notes.data.strokeFromPixels
import com.aungheinmin.notes.data.strokeHit
import com.aungheinmin.notes.ui.theme.LocalDarkTheme

private val MinCellWidth = 88.dp
private val CellMinHeight = 36.dp

/** A cell of the table that is embed number [embed] in the doc. */
data class CellRef(val embed: Int, val row: Int, val column: Int)

/**
 * A table typed into in place. The outer border belongs to the container, so all four edges show however the grid
 * scrolls, and each cell only draws the lines it shares with the cell to its right and below. While [active], empty
 * cells get a faint wash and the row, column and delete buttons show under the table.
 */
@Composable
fun TableBlockView(
    table: TableBlock,
    active: Boolean,
    focusRequest: Pair<Int, Int>?,
    onFocusRequestHandled: () -> Unit,
    onCellFocus: (row: Int, column: Int, focused: Boolean) -> Unit,
    onCellText: (row: Int, column: Int, text: String) -> Unit,
    onTab: (row: Int, column: Int, back: Boolean) -> Unit,
    onDown: (row: Int, column: Int) -> Unit,
    onAddRow: () -> Unit,
    onAddColumn: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val shape = RoundedCornerShape(8.dp)
    val requesters = remember { HashMap<Pair<Int, Int>, FocusRequester>() }
    val handled by rememberUpdatedState(onFocusRequestHandled)
    LaunchedEffect(focusRequest) {
        val target = focusRequest ?: return@LaunchedEffect
        // The cell may have been added in the same change, so let it compose first.
        withFrameNanos {}
        runCatching { requesters[target]?.requestFocus() }
        handled()
    }
    Column(modifier) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .border(1.dp, lineColor, shape)
                .padding(1.dp),
        ) {
            val columnWidth = max(MinCellWidth, maxWidth / table.columnCount)
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                for (r in 0 until table.rowCount) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        for (c in 0 until table.columnCount) {
                            TableCell(
                                text = table.cell(r, c),
                                width = columnWidth,
                                lastRow = r == table.rowCount - 1,
                                lastColumn = c == table.columnCount - 1,
                                active = active,
                                lineColor = lineColor,
                                requester = requesters.getOrPut(r to c) { FocusRequester() },
                                onFocus = { onCellFocus(r, c, it) },
                                onText = { onCellText(r, c, it) },
                                onTab = { back -> onTab(r, c, back) },
                                onDown = { onDown(r, c) },
                            )
                        }
                    }
                }
            }
        }
        if (active) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val accent = MaterialTheme.colorScheme.primary
                TableChip(stringResource(R.string.add_row), stringResource(R.string.add_row_description), accent, Icons.Filled.Add, onAddRow)
                TableChip(
                    stringResource(R.string.add_column),
                    stringResource(R.string.add_column_description),
                    accent,
                    Icons.Filled.Add,
                    onAddColumn,
                )
                Spacer(Modifier.weight(1f))
                TableChip(stringResource(R.string.delete), stringResource(R.string.delete_table), MaterialTheme.colorScheme.error, null, onDelete)
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    width: Dp,
    lastRow: Boolean,
    lastColumn: Boolean,
    active: Boolean,
    lineColor: Color,
    requester: FocusRequester,
    onFocus: (Boolean) -> Unit,
    onText: (String) -> Unit,
    onTab: (back: Boolean) -> Unit,
    onDown: () -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    // Undo and redo change the cell from outside.
    LaunchedEffect(text) { if (field.text != text) field = TextFieldValue(text, TextRange(text.length)) }
    var focused by remember { mutableStateOf(false) }
    val latestFocus by rememberUpdatedState(onFocus)
    // A cell taken away by undo while focused never reports losing focus.
    DisposableEffect(Unit) { onDispose { latestFocus(false) } }
    val accent = MaterialTheme.colorScheme.primary
    val wash = active && text.isEmpty()
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .heightIn(min = CellMinHeight)
            .drawBehind {
                val line = 1.dp.toPx()
                if (wash) drawRect(accent.copy(alpha = 0.07f))
                if (!lastColumn) drawRect(lineColor, Offset(size.width - line, 0f), Size(line, size.height))
                if (!lastRow) drawRect(lineColor, Offset(0f, size.height - line), Size(size.width, line))
                if (focused) {
                    val ring = 2.dp.toPx()
                    drawRect(accent, Offset(ring / 2, ring / 2), Size(size.width - ring, size.height - ring), style = StrokeStyle(ring))
                }
            },
    ) {
        BasicTextField(
            value = field,
            onValueChange = { next ->
                if ('\n' in next.text) {
                    val enter = next.text.length == field.text.length + 1 &&
                        next.text.count { it == '\n' } == field.text.count { it == '\n' } + 1
                    if (enter) {
                        onDown()
                        return@BasicTextField
                    }
                }
                val clean = next.copy(text = next.text.replace('\n', ' '))
                field = clean
                if (clean.text != text) onText(clean.text)
            },
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { onDown() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(requester)
                .onFocusChanged {
                    focused = it.isFocused
                    onFocus(it.isFocused)
                }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Tab) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) onTab(event.isShiftPressed)
                    true
                }
                .padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TableChip(label: String, description: String, color: Color, icon: ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(start = if (icon != null) 8.dp else 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

enum class DrawTool { PEN, MARKER, ERASER }

private const val PEN_WIDTH = 0.01f
private const val MARKER_WIDTH = 0.045f
private const val MARKER_ALPHA = 0.35f
private const val ERASER_RADIUS = 0.035f

@Immutable
class InkPalette(private val colors: List<Color>) {
    operator fun get(ink: InkColor): Color = colors[ink.ordinal]
}

/** Ink follows the theme, so black strokes show white in dark mode. */
val inkPalette: InkPalette
    @Composable @ReadOnlyComposable
    get() {
        val dark = LocalDarkTheme.current
        return InkPalette(
            listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.onSurface,
                if (dark) Color(0xFFFF6961) else Color(0xFFD70015),
                if (dark) Color(0xFF30D158) else Color(0xFF248A3D),
            ),
        )
    }

/**
 * A drawing in the note. Closed, it shows the strokes and a tap opens it; [open], the canvas takes every touch so
 * drawing never scrolls the note, and the tools show under it.
 */
@Composable
fun DrawingBlockView(
    drawing: DrawingBlock,
    open: Boolean,
    tool: DrawTool,
    color: InkColor,
    onOpen: () -> Unit,
    onStroke: (Stroke) -> Unit,
    onErase: (Set<Int>) -> Unit,
    onTool: (DrawTool) -> Unit,
    onColor: (InkColor) -> Unit,
    onUndoStroke: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inks = inkPalette
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(10.dp)
    var live by remember { mutableStateOf(emptyList<Float>()) }
    var erased by remember { mutableStateOf(emptySet<Int>()) }
    val latestDrawing by rememberUpdatedState(drawing)
    val latestTool by rememberUpdatedState(tool)
    val latestColor by rememberUpdatedState(color)
    val latestOpen by rememberUpdatedState(onOpen)
    val latestStroke by rememberUpdatedState(onStroke)
    val latestErase by rememberUpdatedState(onErase)
    val description = stringResource(R.string.drawing)
    val liveTool = if (tool == DrawTool.MARKER) StrokeTool.MARKER else StrokeTool.PEN

    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f / drawing.aspect)
                .clip(shape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                .border(
                    if (open) 1.5.dp else 1.dp,
                    if (open) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                    shape,
                )
                .semantics { contentDescription = description }
                .pointerInput(open) {
                    if (!open) {
                        detectTapGestures(onTap = { latestOpen() })
                        return@pointerInput
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        fun at(p: Offset) = Offset(p.x.coerceIn(0f, w), p.y.coerceIn(0f, h))
                        val erasing = latestTool == DrawTool.ERASER
                        val hit = HashSet<Int>()
                        val points = ArrayList<Float>()
                        var last = at(down.position)
                        fun touch(p: Offset) {
                            if (erasing) {
                                val strokes = latestDrawing.strokes
                                strokes.indices.filterTo(hit) { strokeHit(strokes[it], p.x / w, p.y / w, ERASER_RADIUS) }
                                erased = hit.toSet()
                            } else {
                                points += p.x
                                points += p.y
                                live = points.map { it / w }
                            }
                        }
                        touch(last)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            event.changes.forEach { it.consume() }
                            if (!change.pressed) break
                            val p = at(change.position)
                            if ((p - last).getDistance() < 2f) continue
                            last = p
                            touch(p)
                        }
                        if (erasing) {
                            if (hit.isNotEmpty()) latestErase(hit.toSet())
                            erased = emptySet()
                        } else {
                            val kind = if (latestTool == DrawTool.MARKER) StrokeTool.MARKER else StrokeTool.PEN
                            val width = if (kind == StrokeTool.MARKER) MARKER_WIDTH else PEN_WIDTH
                            latestStroke(strokeFromPixels(kind, latestColor, width, points, w))
                            live = emptyList()
                        }
                    }
                }
                .drawBehind {
                    drawing.strokes.forEachIndexed { i, s ->
                        if (i !in erased) drawInk(s.points, s.tool, inks[s.color], s.width)
                    }
                    if (live.isNotEmpty()) {
                        drawInk(live, liveTool, inks[color], if (liveTool == StrokeTool.MARKER) MARKER_WIDTH else PEN_WIDTH)
                    }
                },
        )
        if (open) {
            DrawingTools(
                tool = tool,
                color = color,
                inks = inks,
                canUndo = drawing.strokes.isNotEmpty(),
                onTool = onTool,
                onColor = onColor,
                onUndoStroke = onUndoStroke,
                onDelete = onDelete,
                onDone = onDone,
            )
        }
    }
}

private fun DrawScope.drawInk(points: List<Float>, tool: StrokeTool, color: Color, width: Float) {
    if (points.size < 2) return
    val w = size.width
    val lineWidth = (width * w).coerceAtLeast(1f)
    val alpha = if (tool == StrokeTool.MARKER) MARKER_ALPHA else 1f
    if (points.size == 2) {
        drawCircle(color, lineWidth / 2, Offset(points[0] * w, points[1] * w), alpha = alpha)
        return
    }
    val path = Path().apply {
        moveTo(points[0] * w, points[1] * w)
        var i = 2
        while (i < points.size - 2) {
            quadraticTo(
                points[i] * w,
                points[i + 1] * w,
                (points[i] + points[i + 2]) / 2 * w,
                (points[i + 1] + points[i + 3]) / 2 * w,
            )
            i += 2
        }
        lineTo(points[points.size - 2] * w, points[points.size - 1] * w)
    }
    drawPath(path, color, alpha, style = StrokeStyle(lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val InkLabels = listOf(R.string.ink_accent, R.string.ink_ink, R.string.ink_red, R.string.ink_green)

@Composable
private fun DrawingTools(
    tool: DrawTool,
    color: InkColor,
    inks: InkPalette,
    canUndo: Boolean,
    onTool: (DrawTool) -> Unit,
    onColor: (InkColor) -> Unit,
    onUndoStroke: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(NotesIcons.Pen, stringResource(R.string.pen), selected = tool == DrawTool.PEN) { onTool(DrawTool.PEN) }
            ToolButton(NotesIcons.Marker, stringResource(R.string.marker), selected = tool == DrawTool.MARKER) { onTool(DrawTool.MARKER) }
            ToolButton(NotesIcons.Eraser, stringResource(R.string.eraser), selected = tool == DrawTool.ERASER) { onTool(DrawTool.ERASER) }
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(width = 1.dp, height = 20.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            InkColor.entries.forEach { ink ->
                val on = ink == color && tool != DrawTool.ERASER
                val label = stringResource(InkLabels[ink.ordinal])
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                        .selectable(selected = on, role = Role.RadioButton) { onColor(ink) }
                        .semantics { contentDescription = label }
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(inks[ink])
                        .border(1.dp, Color.Gray.copy(alpha = 0.35f), CircleShape),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(NotesIcons.Undo, stringResource(R.string.undo_stroke), enabled = canUndo, onClick = onUndoStroke)
            ToolButton(Icons.Outlined.Delete, stringResource(R.string.delete_drawing), onClick = onDelete)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(role = Role.Button, onClick = onDone)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.done),
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    description: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(18.dp))
    }
}
