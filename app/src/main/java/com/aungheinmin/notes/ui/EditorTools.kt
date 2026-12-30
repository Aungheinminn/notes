package com.aungheinmin.notes.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.FormatState
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.Marks

/**
 * The rounded bar of editor tools: Aa, Checklist, Table, Pen and Budget. [compact] shrinks it, without Aa, to leave room
 * for [FindButton]. [onBudget] null is a note that can't have a budget; [budgetOn] says it has one.
 */
@Composable
fun EditorToolbar(
    onFormat: () -> Unit,
    onChecklist: () -> Unit,
    onTable: () -> Unit,
    onDrawing: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onBudget: (() -> Unit)? = null,
    budgetOn: Boolean = false,
) {
    val accent = MaterialTheme.colorScheme.primary
    val width by animateFloatAsState(if (compact && onBudget == null) 0.5f else 1f, label = "toolbar width")
    val end by animateDpAsState(if (compact && onBudget != null) 88.dp else 12.dp, label = "toolbar end")
    Row(
        modifier
            .fillMaxWidth(width)
            .padding(start = 12.dp, end = end, top = 6.dp, bottom = 8.dp)
            .height(44.dp)
            .floatingPill()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Formatting only means something while typing.
        if (!compact) {
            val format = stringResource(R.string.format)
            ToolbarButton(onClick = onFormat, modifier = Modifier.semantics { contentDescription = format }) {
                Text(stringResource(R.string.format_short), color = accent, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            }
        }
        ToolbarButton(onClick = onChecklist) {
            Icon(NotesIcons.Checklist, contentDescription = stringResource(R.string.checklist), tint = accent)
        }
        ToolbarButton(onClick = onTable) {
            Icon(NotesIcons.Table, contentDescription = stringResource(R.string.table), tint = accent)
        }
        ToolbarButton(onClick = onDrawing) {
            Icon(NotesIcons.Nib, contentDescription = stringResource(R.string.drawing), tint = accent)
        }
        if (onBudget != null) {
            ToolbarButton(onClick = onBudget, modifier = Modifier.semantics { selected = budgetOn }, on = budgetOn) {
                Icon(
                    NotesIcons.Wallet,
                    contentDescription = stringResource(R.string.budget),
                    tint = if (budgetOn) MaterialTheme.colorScheme.onPrimary else accent,
                )
            }
        }
    }
}

/** Opens [FindBar]; it sits across from the toolbar while the note is only being read. */
@Composable
fun FindButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(end = 12.dp, top = 6.dp, bottom = 8.dp)
            .size(44.dp)
            .floatingPill()
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(NotesIcons.Search, contentDescription = stringResource(R.string.find_in_note), tint = MaterialTheme.colorScheme.primary)
    }
}

/**
 * Find in note, in the toolbar's place. [current] counts from 0. The keyboard's search key only puts the keyboard
 * away; [onClose] is what ends the search. [focus] brings the keyboard up once, and is reported back through
 * [onFocused].
 */
@Composable
fun FindBar(
    query: String,
    onQuery: (String) -> Unit,
    current: Int,
    count: Int,
    onStep: (Int) -> Unit,
    onClose: () -> Unit,
    controller: PlatformTextInputController,
    focus: Boolean,
    onFocused: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LaunchedEffect(focus) {
        if (!focus) return@LaunchedEffect
        withFrameNanos {}
        controller.focus()
        onFocused()
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
            .height(44.dp)
            .floatingPill()
            .border(1.5.dp, accent.copy(alpha = 0.55f), CircleShape)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NotesIcons.Search, contentDescription = null, tint = accent, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.find_in_note), style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 1)
            }
            PlatformTextInput(
                value = query,
                onValueChange = { if (it != query) onQuery(it) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorColor = accent,
                imeAction = EditorInfo.IME_ACTION_SEARCH,
                onImeAction = controller::clearFocus,
                onFocusChange = onFocusChange,
                controller = controller,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotBlank()) {
            Text(
                if (count == 0) stringResource(R.string.find_none) else stringResource(R.string.find_count, current + 1, count),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        if (query.isBlank() || count > 0) {
            val tint = if (count > 0) accent else muted.copy(alpha = 0.45f)
            IconButton(onClick = { onStep(-1) }, enabled = count > 0, modifier = Modifier.size(36.dp)) {
                Icon(NotesIcons.Up, contentDescription = stringResource(R.string.find_previous), tint = tint, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = { onStep(1) }, enabled = count > 0, modifier = Modifier.size(36.dp)) {
                Icon(NotesIcons.Down, contentDescription = stringResource(R.string.find_next), tint = tint, modifier = Modifier.size(22.dp))
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
            Icon(
                NotesIcons.Close,
                contentDescription = stringResource(R.string.close_search),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RowScope.ToolbarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .weight(1f)
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .then(if (on) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Commands from the format panel, applied to the selection or the caret's line. */
interface FormatActions {
    fun style(style: LineStyle)
    fun mark(bit: Int)
    fun color(color: Int)
    fun list(kind: ListKind)
    fun indent(delta: Int)
    fun quote()
}

/**
 * Shown in the keyboard's place; [minHeight] keeps it about as tall as the keyboard it replaces. The custom color
 * swatch swaps its content for a color picker in the same panel.
 */
@Composable
fun FormatPanel(
    state: FormatState?,
    actions: FormatActions,
    onClose: () -> Unit,
    minHeight: Dp,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    Surface(
        modifier.fillMaxWidth().heightIn(min = minHeight),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 8.dp,
    ) {
        if (picking) {
            ColorPicker(
                current = state?.color,
                onPick = { color ->
                    picking = false
                    if (color != state?.color) actions.color(color)
                },
                onBack = { picking = false },
            )
        } else Column(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.format),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        NotesIcons.CloseBold,
                        contentDescription = stringResource(R.string.close_format),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            StyleRow(state?.style, actions)
            ColorRow(state?.color, actions, onCustom = { picking = true })
            Segments {
                MarkButton(state, Marks.BOLD, R.string.bold, actions) { Text("B", fontWeight = FontWeight.Bold) }
                MarkButton(state, Marks.ITALIC, R.string.italic, actions) {
                    Text("I", fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
                }
                MarkButton(state, Marks.UNDERLINE, R.string.underline, actions) {
                    Text("U", textDecoration = TextDecoration.Underline)
                }
                MarkButton(state, Marks.STRIKE, R.string.strikethrough, actions) {
                    Text("S", textDecoration = TextDecoration.LineThrough)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Segments(Modifier.weight(3f)) {
                    ListButton(state, ListKind.BULLET, NotesIcons.ListBulleted, R.string.list_bulleted, actions)
                    ListButton(state, ListKind.DASH, NotesIcons.ListDashed, R.string.list_dashed, actions)
                    ListButton(state, ListKind.NUMBER, NotesIcons.ListNumbered, R.string.list_numbered, actions)
                }
                Segments(Modifier.weight(2f)) {
                    SegmentButton(on = null, onClick = { actions.indent(-1) }) {
                        Icon(NotesIcons.Outdent, contentDescription = stringResource(R.string.outdent))
                    }
                    SegmentButton(on = null, onClick = { actions.indent(1) }) {
                        Icon(NotesIcons.Indent, contentDescription = stringResource(R.string.indent))
                    }
                }
                Segments(Modifier.weight(1f)) {
                    SegmentButton(on = state?.quote == true, onClick = actions::quote) {
                        Icon(NotesIcons.Quote, contentDescription = stringResource(R.string.block_quote))
                    }
                }
            }
        }
    }
}

private val StyleLabels = listOf(
    LineStyle.TITLE to R.string.style_title,
    LineStyle.HEADING to R.string.style_heading,
    LineStyle.SUBHEADING to R.string.style_subheading,
    LineStyle.BODY to R.string.style_body,
    LineStyle.MONOSPACED to R.string.style_monospaced,
)

@Composable
private fun StyleRow(current: LineStyle?, actions: FormatActions) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((style, label) in StyleLabels) {
            val on = style == current
            Box(
                Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .selectable(selected = on, role = Role.RadioButton) { actions.style(style) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val look = when (style) {
                    LineStyle.TITLE -> Triple(17.sp, FontWeight.Bold, null)
                    LineStyle.HEADING -> Triple(15.sp, FontWeight.Bold, null)
                    LineStyle.SUBHEADING -> Triple(14.sp, FontWeight.Medium, null)
                    LineStyle.BODY -> Triple(14.sp, FontWeight.Normal, null)
                    LineStyle.MONOSPACED -> Triple(13.sp, FontWeight.Normal, FontFamily.Monospace)
                }
                Text(
                    stringResource(label),
                    fontSize = look.first,
                    fontWeight = look.second,
                    fontFamily = look.third,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

private val ColorLabels = listOf(
    R.string.text_color_default,
    R.string.text_color_blue,
    R.string.text_color_mint,
    R.string.text_color_orange,
    R.string.text_color_pink,
)

private val Rainbow = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color.hsv(it, 1f, 1f) }

@Composable
private fun ColorRow(current: Int?, actions: FormatActions, onCustom: () -> Unit) {
    val colors = textColors
    Row(
        Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ColorLabels.forEachIndexed { i, label ->
            val fill = if (i == 0) MaterialTheme.colorScheme.surfaceContainerHigh else colors[i]
            Swatch(on = current == i, ring = colors[i], fill = SolidColor(fill), label = stringResource(label),
                onClick = { actions.color(i) }) {
                if (i == 0) {
                    Text(
                        "A",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Default),
                    )
                }
            }
        }
        val custom = current?.takeIf(Marks::isCustom)?.let { textColor(it, colors) }
        Swatch(
            on = custom != null,
            ring = custom ?: Color.Transparent,
            fill = if (custom != null) SolidColor(custom) else Brush.sweepGradient(Rainbow),
            label = stringResource(R.string.text_color_custom),
            onClick = onCustom,
            edge = if (custom != null) Brush.sweepGradient(Rainbow) else null,
        )
    }
}

/** One round color choice; [edge], when given, replaces the hairline around the fill with a thicker ring. */
@Composable
private fun Swatch(
    on: Boolean,
    ring: Color,
    fill: Brush,
    label: String,
    onClick: () -> Unit,
    edge: Brush? = null,
    content: @Composable () -> Unit = {},
) {
    val gap = MaterialTheme.colorScheme.surfaceContainer
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .then(if (on) Modifier.border(2.dp, ring, CircleShape) else Modifier)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(3.dp)
            .clip(CircleShape)
            .then(if (on) Modifier.border(2.dp, gap, CircleShape) else Modifier)
            .background(fill)
            .then(
                if (edge != null) Modifier.border(3.dp, edge, CircleShape)
                else Modifier.border(1.dp, Color.Gray.copy(alpha = 0.3f), CircleShape)
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Picks any text color by hue, saturation and brightness; [onPick] gets it as a [Marks.customColor]. */
@Composable
private fun ColorPicker(current: Int?, onPick: (Int) -> Unit, onBack: () -> Unit) {
    val start = remember {
        FloatArray(3).also { hsv ->
            val rgb = current?.takeIf(Marks::isCustom)?.let { it and 0xFFFFFF } ?: 0x2F80ED
            android.graphics.Color.colorToHSV(rgb or (0xFF shl 24), hsv)
        }
    }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    val picked = Color.hsv(hue, saturation, brightness)

    Column(
        Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(NotesIcons.Back, contentDescription = stringResource(R.string.back), modifier = Modifier.size(20.dp))
            }
            Text(
                stringResource(R.string.text_color),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onPick(Marks.customColor(picked.toArgb())) }) {
                Text(stringResource(R.string.done), fontWeight = FontWeight.SemiBold)
            }
        }
        val pure = Color.hsv(hue, 1f, 1f)
        Box(
            Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(listOf(Color.White, pure)))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .trackTouch { x, y ->
                    saturation = x
                    brightness = 1f - y
                }
                .drawWithContent {
                    drawContent()
                    val at = Offset(saturation * size.width, (1f - brightness) * size.height)
                    drawCircle(picked, radius = 9.dp.toPx(), center = at)
                    drawCircle(Color.White, radius = 10.dp.toPx(), center = at, style = Stroke(3.dp.toPx()))
                },
        )
        Box(
            Modifier
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(Rainbow))
                .trackTouch { x, _ -> hue = x * 360f }
                .drawWithContent {
                    drawContent()
                    val at = Offset((hue / 360f * size.width).coerceIn(10.dp.toPx(), size.width - 10.dp.toPx()), size.height / 2)
                    drawCircle(pure, radius = 8.dp.toPx(), center = at)
                    drawCircle(Color.White, radius = 9.dp.toPx(), center = at, style = Stroke(3.dp.toPx()))
                },
        )
        Row(
            Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(picked)
                    .border(1.dp, Color.Gray.copy(alpha = 0.3f), CircleShape),
            )
            Text("Aa", color = picked, fontSize = 28.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Reports each touch and drag inside the element as fractions of its width and height, clamped to 0..1. */
private fun Modifier.trackTouch(onMove: (x: Float, y: Float) -> Unit): Modifier = pointerInput(Unit) {
    fun report(change: PointerInputChange, size: IntSize) {
        change.consume()
        onMove(
            (change.position.x / size.width).coerceIn(0f, 1f),
            (change.position.y / size.height).coerceIn(0f, 1f),
        )
    }
    awaitEachGesture {
        val down = awaitFirstDown()
        report(down, size)
        drag(down.id) { report(it, size) }
    }
}

@Composable
private fun Segments(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/** [on] null is a plain button; otherwise it toggles and shows its state. */
@Composable
private fun RowScope.SegmentButton(
    on: Boolean?,
    onClick: () -> Unit,
    description: String? = null,
    content: @Composable () -> Unit,
) {
    val lit = on == true
    val interaction = if (on == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(value = on, role = Role.Checkbox) { onClick() }
    }
    Box(
        Modifier
            .weight(1f)
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (lit) MaterialTheme.colorScheme.primary else Color.Transparent)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .then(interaction),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (lit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        CompositionLocalProvider(
            LocalContentColor provides tint,
            LocalTextStyle provides MaterialTheme.typography.titleMedium.copy(color = tint),
        ) { content() }
    }
}

@Composable
private fun RowScope.MarkButton(
    state: FormatState?,
    bit: Int,
    label: Int,
    actions: FormatActions,
    content: @Composable () -> Unit,
) {
    SegmentButton(
        on = state != null && state.marks and bit != 0,
        onClick = { actions.mark(bit) },
        description = stringResource(label),
        content = content,
    )
}

@Composable
private fun RowScope.ListButton(state: FormatState?, kind: ListKind, icon: ImageVector, label: Int, actions: FormatActions) {
    SegmentButton(on = state?.list == kind, onClick = { actions.list(kind) }) {
        Icon(icon, contentDescription = stringResource(label), modifier = Modifier.size(20.dp))
    }
}
