package com.aungheinmin.notes.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.LineStyle
import com.aungheinmin.notes.data.ListKind
import com.aungheinmin.notes.data.Marks
import com.aungheinmin.notes.data.RichDoc
import com.aungheinmin.notes.data.RichLine
import com.aungheinmin.notes.data.findLinks
import kotlin.math.abs
import kotlin.math.roundToInt

/** The editor's colors as ARGB. [rule] null turns the ruled lines off. */
data class EditorLook(
    val text: List<Int>,
    val muted: Int,
    val accent: Int,
    val onAccent: Int,
    val rule: Int?,
    val hint: Int,
    val calc: Int,
    val highlight: Int,
    val textScale: Float,
)

/** Lets the editor screen move focus, the keyboard and scrolling around the [RichEditText]. */
class RichEditorController {
    internal var view: RichEditText? = null

    fun focus(showKeyboard: Boolean) {
        val v = view ?: return
        v.requestFocus()
        if (showKeyboard) showKeyboard()
    }

    fun showKeyboard() {
        val v = view ?: return
        if (!v.hasWindowFocus()) {
            // Opened from a shortcut or a tile, the window gets focus late, and asking before then shows nothing.
            v.viewTreeObserver.addOnWindowFocusChangeListener(object : ViewTreeObserver.OnWindowFocusChangeListener {
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    if (!hasFocus) return
                    v.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                    if (v.hasFocus()) showKeyboard()
                }
            })
            return
        }
        v.post { v.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(v, 0) }
    }

    fun hideKeyboard() {
        val v = view ?: return
        v.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    fun clearFocus() {
        view?.clearFocus()
    }

    /** The caret at [offset], in the view's own coordinates. */
    fun caretRect(offset: Int): Rect? = view?.caretRect(offset)

    /** Around the text from the first to the last character of [range]. */
    fun rangeRect(range: IntRange): Rect? {
        val from = caretRect(range.first) ?: return null
        val to = caretRect(range.last) ?: return null
        return Rect(minOf(from.left, to.left), from.top, maxOf(from.right, to.right), to.bottom)
    }

    fun lineRect(line: Int): Rect? = view?.lineRect(line)

    /** How wide a table or drawing is. They run on past the room kept beside checklist items. */
    val textWidth: Int? get() = view?.let { it.width - 2 * it.totalPaddingLeft }?.takeIf { it > 0 }
}

/** Where the first row of the checklist item on [line] is, in the view's own coordinates. */
data class ItemTop(val line: Int, val top: Int, val height: Int)

/**
 * The note editor's text: a platform [EditText] showing the doc's plain text, the same text and offsets the doc
 * model edits, styled with spans. Compose's own text field can stop taking any input after a backspace with some
 * keyboards, Burmese ones among them; EditText is what keyboards are built against, which is how Kashy got past it.
 *
 * Boxes, list markers, quote bars, ruled lines and the title and sum hints aren't text, so the view draws them
 * behind the text. Embeds are an invisible character on a line as tall as the block the screen lays over it.
 */
@SuppressLint("ViewConstructor")
class RichEditText(context: Context) : EditText(context) {
    /** Returns whether the doc took the text as typed; if not, [show] brings the doc's text back. */
    var onTextInput: ((text: String, selectionStart: Int, selectionEnd: Int) -> Boolean)? = null
    var onSelection: ((start: Int, end: Int) -> Unit)? = null
    var onCheckbox: ((line: Int) -> Unit)? = null
    var onLink: ((String) -> Unit)? = null
    var onTextTap: (() -> Unit)? = null
    var onEmbedTops: ((List<Int>) -> Unit)? = null
    var onItemTops: ((List<ItemTop>) -> Unit)? = null

    var linksOpen = false
    var titleHint = ""
    var calcAnswer: String? = null
    var flashLines: IntRange? = null

    /** Matches for what is being looked for, and the one being shown. */
    var found: List<IntRange> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var foundCurrent: IntRange? = null
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** While true, touching the note only calls [onHeldTouch]: no caret, no box ticked and no link opened. */
    var holdTouches = false
    var onHeldTouch: (() -> Unit)? = null
    private var held = false
    var flashAlpha = 0f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    // Set once the constructor is done: TextView calls overridden methods from its own constructor.
    private var ready = false
    private var doc: RichDoc = RichDoc.EMPTY
    private var density = Density(context.resources.displayMetrics.density)
    private var look: EditorLook? = null
    private var embedHeights: List<Int> = emptyList()
    private var applying = false
    private var pendingSync = false
    private val lineSpans = ArrayList<LineSpans>()
    private var reportedEmbedTops: List<Int>? = null
    private var reportedItemTops: List<ItemTop> = emptyList()
    private var itemRoom = 0

    private val noto: Typeface? = ResourcesCompat.getFont(context, R.font.noto_sans_myanmar)
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = noto }
    private val path = Path()
    private val rect = RectF()

    private var ownCaretX: Float? = null
    private var caretShown = true
    private val blink = object : Runnable {
        override fun run() {
            if (ownCaretX == null) return
            caretShown = !caretShown
            invalidate()
            postDelayed(this, BLINK_MS)
        }
    }

    private var pressedBox: Int? = null
    private var pressedLink: String? = null
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isSingleLine = false
        setHorizontallyScrolling(false)
        maxLines = Int.MAX_VALUE
        includeFontPadding = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isFallbackLineSpacing = false
        // After the input type and line mode, which can reset it.
        typeface = noto
        isSaveEnabled = false
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (applying || s == null) return
                pendingSync = onTextInput?.invoke(s.toString(), selectionStart, selectionEnd) == false
            }
        })
        ready = true
    }

    private fun scaledLook(style: LineStyle): LineLook = lineLook(style, look?.textScale ?: 1f)

    private fun px(dp: Dp): Float = with(density) { dp.toPx() }

    /**
     * Sizes and colors; call before [show]. Changing them restyles the whole text. [itemRoom] is how much is kept free
     * at the right for what the screen lays over the checklist items, or 0 when it lays nothing. Android can only
     * narrow a single paragraph from its start, so every line gives up the room, not just the items.
     */
    fun configure(look: EditorLook, density: Density, embedHeights: List<Int>, minHeightPx: Int, itemRoom: Int) {
        val restyle = look != this.look || density != this.density || embedHeights != this.embedHeights
        this.look = look
        this.density = density
        this.embedHeights = embedHeights
        if (restyle) {
            val body = scaledLook(LineStyle.BODY)
            val bodySize = with(density) { body.size.toPx() }
            val bodyHeight = with(density) { body.lineHeight.toPx() }
            textPaint.textSize = bodySize
            val natural = textPaint.fontMetrics.let { it.descent - it.ascent }
            // An empty last line takes no paragraph spans, so its height comes from the base size alone.
            setTextSize(TypedValue.COMPLEX_UNIT_PX, bodySize * bodyHeight / natural)
            setTextColor(look.text[0])
            highlightColor = look.highlight
            val padH = px(TextPaddingH).roundToInt()
            val padV = px(TextPaddingV).roundToInt()
            setPadding(padH, padV, maxOf(padH, itemRoom), padV)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val inset = px(CaretInset).roundToInt()
                val caret = GradientDrawable().apply {
                    setColor(look.accent)
                    setSize(px(2.dp).roundToInt(), 1)
                }
                textCursorDrawable = InsetDrawable(caret, 0, inset, 0, inset)
            }
            clearLineSpans()
        } else if (itemRoom != this.itemRoom) {
            setPadding(paddingLeft, paddingTop, maxOf(paddingLeft, itemRoom), paddingBottom)
        }
        this.itemRoom = itemRoom
        if (minHeight != minHeightPx) minHeight = minHeightPx
    }

    /**
     * Shows [doc] with the given selection. Text the keyboard just typed is already here, so this mostly restyles;
     * when the doc's text differs only the changed part is replaced. Call it from outside a keyboard edit, such as
     * on the next frame, so the keyboard's edit is never changed under it.
     */
    fun show(doc: RichDoc, selectionStart: Int, selectionEnd: Int) {
        pendingSync = false
        this.doc = doc
        applying = true
        try {
            val editable = text
            val current = editable.toString()
            if (current != doc.text) {
                val (start, end, replacement) = textEdit(current, doc.text)
                BaseInputConnection.removeComposingSpans(editable)
                editable.replace(start, end, replacement)
                if (hasFocus()) context.getSystemService(InputMethodManager::class.java)?.restartInput(this)
            }
            restyle()
            val n = editable.length
            val s = selectionStart.coerceIn(0, n)
            val e = selectionEnd.coerceIn(0, n)
            if (this.selectionStart != s || this.selectionEnd != e) setSelection(s, e)
        } finally {
            applying = false
        }
        updateCaret()
        invalidate()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (!ready) return
        updateCaret()
        // Until a structural change typed in reaches the view, the keyboard's selection is in the old text.
        if (!applying && !pendingSync) onSelection?.invoke(selStart, selEnd)
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (ready) updateCaret()
    }

    override fun onTextContextMenuItem(id: Int): Boolean =
        // Pasted styles would sit outside the doc's formatting and never be saved.
        super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)

    override fun onDetachedFromWindow() {
        removeCallbacks(blink)
        super.onDetachedFromWindow()
    }

    private class LineSpans(val line: RichLine, val style: LineStyle, val embedHeight: Int, val spans: List<Any>)

    private fun clearLineSpans() {
        val editable = text
        lineSpans.forEach { it.spans.forEach(editable::removeSpan) }
        lineSpans.clear()
    }

    /** Restyles the lines whose content, style or place changed since they were last styled. */
    private fun restyle() {
        val look = look ?: return
        val editable = text
        if (editable.length != doc.text.length) return
        var embeds = 0
        doc.lines.forEachIndexed { i, line ->
            val start = doc.lineStart(i)
            val end = if (i == doc.lines.lastIndex) doc.text.length else doc.lineEnd(i) + 1
            val embedHeight = if (line.embed != null) {
                embedHeights.getOrNull(embeds++) ?: px(EmbedFallbackHeight).roundToInt()
            } else {
                0
            }
            val style = doc.effectiveStyle(i)
            val old = lineSpans.getOrNull(i)
            if (old != null && old.line == line && old.style == style && old.embedHeight == embedHeight &&
                old.spans.firstOrNull()?.let { editable.getSpanStart(it) == start && editable.getSpanEnd(it) == end } == true
            ) {
                return@forEachIndexed
            }
            old?.spans?.forEach(editable::removeSpan)
            val spans = spansFor(line, style, embedHeight, look, start, end)
            spans.forEach { (span, range) -> editable.setSpan(span, range.first, range.last, Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
            val entry = LineSpans(line, style, embedHeight, spans.map { it.first })
            if (i < lineSpans.size) lineSpans[i] = entry else lineSpans.add(entry)
        }
        while (lineSpans.size > doc.lines.size) lineSpans.removeAt(lineSpans.lastIndex).spans.forEach(editable::removeSpan)
    }

    /** A line's spans with their [start, end) ranges stored as first..last; the first is always the paragraph's. */
    private fun spansFor(line: RichLine, style: LineStyle, embedHeight: Int, look: EditorLook, start: Int, end: Int): List<Pair<Any, IntRange>> {
        val textEnd = start + line.text.length
        if (line.embed != null) {
            return listOf(
                HeightSpan(embedHeight, with(density) { 16.dp.toPx() }) to start..end,
                ForegroundColorSpan(0) to start..textEnd,
            )
        }
        val lineLook = scaledLook(style)
        val size = with(density) { lineLook.size.toPx() }
        val out = ArrayList<Pair<Any, IntRange>>()
        out += HeightSpan(with(density) { lineLook.lineHeight.toPx() }.roundToInt(), size) to start..end
        val textX = px(geometry(line).textX).roundToInt()
        if (textX > 0) out += LeadingMarginSpan.Standard(textX) to start..end
        out += AbsoluteSizeSpan(size.roundToInt()) to start..textEnd
        if (lineLook.weight.weight != 400) out += WeightSpan(lineLook.weight.weight) to start..textEnd
        if (style == LineStyle.MONOSPACED) out += TypefaceSpan("monospace") to start..textEnd

        val checked = line.check == true
        var i = 0
        while (i < line.marks.size) {
            val code = line.marks[i]
            var j = i + 1
            while (j < line.marks.size && line.marks[j] == code) j++
            if (code != 0 || checked) {
                val range = start + i..start + j
                val color = Marks.color(code)
                when {
                    color != 0 -> textColorArgb(color, look.text)?.let { out += ForegroundColorSpan(it) to range }
                    checked -> out += ForegroundColorSpan(look.muted) to range
                }
                if (code and Marks.BOLD != 0) out += StyleSpan(Typeface.BOLD) to range
                if (code and Marks.ITALIC != 0) out += StyleSpan(Typeface.ITALIC) to range
                if (code and Marks.UNDERLINE != 0) out += UnderlineSpan() to range
                if (code and Marks.STRIKE != 0 || checked) out += StrikethroughSpan() to range
            }
            i = j
        }
        for (link in findLinks(line.text)) {
            val range = start + link.first..start + link.last + 1
            out += ForegroundColorSpan(if (checked) look.muted else look.accent) to range
            out += UnderlineSpan() to range
        }
        return out
    }

    /** Whether the drawn doc and the laid-out text agree; for a frame after a structural edit they may not. */
    private fun laidOut(): Layout? = layout?.takeIf { text.length == doc.text.length }

    /**
     * An empty last line takes no paragraph spans, so on a checklist or list line the platform caret would sit over
     * the box or marker. The view draws its own caret there instead.
     */
    private fun updateCaret() {
        val last = doc.lines.last()
        val x = if (hasFocus() && selectionStart == selectionEnd && selectionStart == text.length &&
            doc.lines.size > 1 && last.text.isEmpty() && last.embed == null && text.length == doc.text.length
        ) {
            px(geometry(last).textX).takeIf { it > 0f }
        } else {
            null
        }
        if (x == ownCaretX) return
        ownCaretX = x
        isCursorVisible = x == null
        removeCallbacks(blink)
        if (x != null) {
            caretShown = true
            postDelayed(blink, BLINK_MS)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = laidOut()
        val look = look
        if (layout != null && look != null) {
            canvas.save()
            canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
            look.rule?.let { drawRuledLines(canvas, layout, it) }
            drawFlash(canvas, layout, look)
            drawFound(canvas, layout)
            drawLineDecorations(canvas, layout, look)
            drawTitleHint(canvas, layout, look)
            drawCalcHint(canvas, layout, look)
            canvas.restore()
        }
        super.onDraw(canvas)
        if (layout != null && look != null) {
            val x = ownCaretX
            if (x != null && caretShown) {
                val line = layout.lineCount - 1
                val inset = px(CaretInset)
                drawPaint.style = Paint.Style.FILL
                drawPaint.color = look.accent
                val left = totalPaddingLeft + x
                val top = totalPaddingTop + layout.getLineTop(line) + inset
                val bottom = totalPaddingTop + layout.getLineBottom(line) - inset
                canvas.drawRect(left, top, left + px(2.dp), bottom, drawPaint)
            }
            reportEmbedTops(layout)
            reportItemTops(layout)
        }
    }

    private fun reportEmbedTops(layout: Layout) {
        val tops = doc.embedLines.map { totalPaddingTop + layout.getLineTop(layout.getLineForOffset(doc.lineStart(it))) }
        if (tops == reportedEmbedTops) return
        reportedEmbedTops = tops
        post { onEmbedTops?.invoke(tops) }
    }

    private fun reportItemTops(layout: Layout) {
        val tops = if (itemRoom == 0) emptyList() else doc.lines.mapIndexedNotNull { i, line ->
            if (line.check == null || line.embed != null) return@mapIndexedNotNull null
            val l = layout.getLineForOffset(doc.lineStart(i))
            ItemTop(i, totalPaddingTop + layout.getLineTop(l), layout.getLineBottom(l) - layout.getLineTop(l))
        }
        if (tops == reportedItemTops) return
        reportedItemTops = tops
        post { onItemTops?.invoke(tops) }
    }

    private fun lineSpan(layout: Layout, i: Int): IntRange =
        layout.getLineForOffset(doc.lineStart(i))..layout.getLineForOffset(doc.lineEnd(i))

    /**
     * Ruled lines under every text line, skipping tables and drawings, carried on down to the bottom of the view at
     * body line spacing so an empty page is ruled too. They run out to the view's edges, past the text padding.
     */
    private fun drawRuledLines(canvas: Canvas, layout: Layout, color: Int) {
        val stroke = px(1.dp)
        drawPaint.style = Paint.Style.FILL
        drawPaint.color = color
        val left = -totalPaddingLeft.toFloat()
        val right = (width - totalPaddingLeft).toFloat()
        var bottom = 0f
        for (l in 0 until layout.lineCount) {
            bottom = layout.getLineBottom(l).toFloat()
            val i = doc.lineAt(layout.getLineStart(l).coerceAtMost(doc.text.length))
            if (doc.lines[i].embed != null) continue
            canvas.drawRect(left, bottom - stroke, right, bottom, drawPaint)
        }
        val step = with(density) { scaledLook(LineStyle.BODY).lineHeight.toPx() }
        val end = (height - totalPaddingTop - totalPaddingBottom).toFloat()
        var y = bottom + step
        while (y <= end) {
            canvas.drawRect(left, y - stroke, right, y, drawPaint)
            y += step
        }
    }

    private fun drawFlash(canvas: Canvas, layout: Layout, look: EditorLook) {
        val lines = flashLines ?: return
        if (flashAlpha <= 0f || lines.first > doc.lines.lastIndex) return
        val top = layout.getLineTop(layout.getLineForOffset(doc.lineStart(lines.first))).toFloat()
        val last = lines.last.coerceAtMost(doc.lines.lastIndex)
        val bottom = layout.getLineBottom(layout.getLineForOffset(doc.lineEnd(last))).toFloat()
        val pad = px(6.dp)
        drawPaint.style = Paint.Style.FILL
        drawPaint.color = withAlpha(look.accent, 0.24f * flashAlpha)
        rect.set(-pad, top, layout.width + pad, bottom)
        val radius = px(6.dp)
        canvas.drawRoundRect(rect, radius, radius, drawPaint)
    }

    private fun drawFound(canvas: Canvas, layout: Layout) {
        val pad = px(2.dp)
        val radius = px(4.dp)
        for (range in found) {
            if (range.last >= doc.text.length) continue
            val current = range == foundCurrent
            val size = with(density) { scaledLook(doc.effectiveStyle(doc.lineAt(range.first))).size.toPx() }
            val first = layout.getLineForOffset(range.first)
            val last = layout.getLineForOffset(range.last)
            for (l in first..last) {
                val from = if (l == first) layout.getPrimaryHorizontal(range.first) else layout.getLineLeft(l)
                val end = range.last + 1
                val to = if (l == last && layout.getLineForOffset(end) == l) layout.getPrimaryHorizontal(end) else layout.getLineRight(l)
                val baseline = layout.getLineBaseline(l).toFloat()
                rect.set(minOf(from, to) - pad, baseline - size * 1.05f, maxOf(from, to) + pad, baseline + size * 0.4f)
                drawPaint.style = Paint.Style.FILL
                drawPaint.color = FindMark.copy(alpha = if (current) FIND_CURRENT_ALPHA else FIND_ALPHA).toArgb()
                canvas.drawRoundRect(rect, radius, radius, drawPaint)
                if (current) {
                    drawPaint.style = Paint.Style.STROKE
                    drawPaint.strokeWidth = px(1.5.dp)
                    drawPaint.color = FindMark.toArgb()
                    canvas.drawRoundRect(rect, radius, radius, drawPaint)
                }
            }
        }
    }

    private fun drawLineDecorations(canvas: Canvas, layout: Layout, look: EditorLook) {
        val numbers = doc.listNumbers()
        doc.lines.forEachIndexed { i, line ->
            if (line.check == null && line.list == null && !line.quote) return@forEachIndexed
            val span = lineSpan(layout, i)
            val top = layout.getLineTop(span.first).toFloat()
            val firstBottom = layout.getLineBottom(span.first).toFloat()
            val g = geometry(line)
            g.quoteX?.let {
                drawPaint.style = Paint.Style.FILL
                drawPaint.color = withAlpha(look.muted, 0.7f)
                val x = px(it)
                canvas.drawRect(x, top, x + px(3.dp), layout.getLineBottom(span.last).toFloat(), drawPaint)
            }
            when {
                line.check != null -> drawCheckbox(canvas, line.check, px(g.markerX), (top + firstBottom) / 2, look)
                line.list != null -> {
                    val marker = doc.marker(i, numbers) ?: return@forEachIndexed
                    textPaint.textSize = with(density) { scaledLook(doc.effectiveStyle(i)).size.toPx() }
                    textPaint.color = look.text[0]
                    textPaint.typeface = noto
                    val x = g.markerX + if (line.list == ListKind.BULLET) 6.dp else 4.dp
                    canvas.drawText(marker, px(x), layout.getLineBaseline(span.first).toFloat(), textPaint)
                }
            }
        }
    }

    private fun drawCheckbox(canvas: Canvas, checked: Boolean, left: Float, centerY: Float, look: EditorLook) {
        val side = px(CheckboxSize)
        val top = centerY - side / 2
        val radius = px(5.dp)
        if (checked) {
            drawPaint.style = Paint.Style.FILL
            drawPaint.color = look.accent
            rect.set(left, top, left + side, top + side)
            canvas.drawRoundRect(rect, radius, radius, drawPaint)
            val k = side / 24f
            path.reset()
            path.moveTo(left + 5f * k, top + 12.5f * k)
            path.lineTo(left + 9.5f * k, top + 17f * k)
            path.lineTo(left + 19f * k, top + 7.5f * k)
            drawPaint.style = Paint.Style.STROKE
            drawPaint.strokeWidth = px(2.6.dp)
            drawPaint.strokeCap = Paint.Cap.ROUND
            drawPaint.strokeJoin = Paint.Join.ROUND
            drawPaint.color = look.onAccent
            canvas.drawPath(path, drawPaint)
        } else {
            val stroke = px(2.dp)
            drawPaint.style = Paint.Style.STROKE
            drawPaint.strokeWidth = stroke
            drawPaint.color = look.accent
            rect.set(left + stroke / 2, top + stroke / 2, left + side - stroke / 2, top + side - stroke / 2)
            canvas.drawRoundRect(rect, radius, radius, drawPaint)
        }
    }

    private fun stylePaint(style: LineStyle, color: Int) {
        val lineLook = scaledLook(style)
        textPaint.textSize = with(density) { lineLook.size.toPx() }
        textPaint.color = color
        textPaint.typeface = when {
            style == LineStyle.MONOSPACED -> Typeface.MONOSPACE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> Typeface.create(noto, lineLook.weight.weight, false)
            lineLook.weight.weight >= 600 -> Typeface.create(noto, Typeface.BOLD)
            else -> noto
        }
    }

    /** The title hint faintly in the first line while it is empty. */
    private fun drawTitleHint(canvas: Canvas, layout: Layout, look: EditorLook) {
        val first = doc.lines.first()
        if (first.text.isNotEmpty() || first.embed != null || titleHint.isEmpty()) return
        stylePaint(doc.effectiveStyle(0), look.hint)
        canvas.drawText(titleHint, px(geometry(first).textX), layout.getLineBaseline(0).toFloat(), textPaint)
    }

    /** The answer to a sum, faintly after the caret until a space takes it into the text. */
    private fun drawCalcHint(canvas: Canvas, layout: Layout, look: EditorLook) {
        val answer = calcAnswer ?: return
        val caret = selectionStart.takeIf { it == selectionEnd && it in 0..doc.text.length } ?: return
        stylePaint(doc.effectiveStyle(doc.lineAt(caret)), look.calc)
        val x = layout.getPrimaryHorizontal(caret) + px(2.dp)
        canvas.drawText(answer, x, layout.getLineBaseline(layout.getLineForOffset(caret)).toFloat(), textPaint)
    }

    fun caretRect(offset: Int): Rect? {
        val layout = layout ?: return null
        val o = offset.coerceIn(0, text.length)
        val line = layout.getLineForOffset(o)
        val x = totalPaddingLeft + (ownCaretX?.takeIf { o == text.length } ?: layout.getPrimaryHorizontal(o))
        return Rect(x, (totalPaddingTop + layout.getLineTop(line)).toFloat(), x + 1f, (totalPaddingTop + layout.getLineBottom(line)).toFloat())
    }

    fun lineRect(line: Int): Rect? {
        val layout = laidOut() ?: return null
        if (line > doc.lines.lastIndex) return null
        val l = layout.getLineForOffset(doc.lineStart(line))
        return Rect(0f, (totalPaddingTop + layout.getLineTop(l)).toFloat(), 1f, (totalPaddingTop + layout.getLineBottom(l)).toFloat())
    }

    /** The checklist line whose box is at ([x], [y]) in layout coordinates, or null. */
    private fun checkboxAt(x: Float, y: Float): Int? {
        val layout = laidOut() ?: return null
        if (y < 0 || y > layout.height) return null
        val l = layout.getLineForVertical(y.toInt())
        val i = doc.lineAt(layout.getOffsetForHorizontal(l, x).coerceAtMost(doc.text.length))
        val line = doc.lines[i]
        if (line.check == null) return null
        val span = lineSpan(layout, i)
        if (y < layout.getLineTop(span.first) || y > layout.getLineBottom(span.last)) return null
        val slop = px(8.dp)
        val boxX = px(geometry(line).markerX)
        return i.takeIf { x >= boxX - slop && x <= boxX + px(CheckboxSize) + slop }
    }

    /** The web address under ([x], [y]) in layout coordinates, or null. */
    private fun linkAt(x: Float, y: Float): String? {
        val layout = laidOut() ?: return null
        if (doc.text.isEmpty() || y < 0 || y > layout.height) return null
        val l = layout.getLineForVertical(y.toInt())
        val nearest = layout.getOffsetForHorizontal(l, x)
        // The nearest caret position can be just past the character under the finger.
        val offset = listOf(nearest - 1, nearest).firstOrNull { o ->
            if (o !in 0 until doc.text.length || layout.getLineForOffset(o) != l) return@firstOrNull false
            val a = layout.getPrimaryHorizontal(o)
            val b = if (o + 1 <= doc.text.length && layout.getLineForOffset(o + 1) == l) layout.getPrimaryHorizontal(o + 1) else layout.getLineRight(l)
            x >= minOf(a, b) && x <= maxOf(a, b)
        } ?: return null
        val i = doc.lineAt(offset)
        val line = doc.lines[i]
        if (line.embed != null) return null
        val col = offset - doc.lineStart(i)
        return findLinks(line.text).firstOrNull { col in it }?.let { line.text.substring(it.first, it.last + 1) }
    }

    /**
     * A tap on a box toggles it without moving the caret, and out of editing a tap on a link opens it, as in Apple
     * Notes. Any other short tap is reported and then handled as usual.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x - totalPaddingLeft
        val y = event.y - totalPaddingTop + scrollY
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            held = holdTouches
            if (held) onHeldTouch?.invoke()
        }
        if (held) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pressedBox = checkboxAt(x, y)
                pressedLink = if (pressedBox == null && linksOpen) linkAt(x, y) else null
                if (pressedBox != null || pressedLink != null) return true
            }
            MotionEvent.ACTION_MOVE -> if (pressedBox != null || pressedLink != null) {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                    pressedBox = null
                    pressedLink = null
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val box = pressedBox
                val link = pressedLink
                pressedBox = null
                pressedLink = null
                when {
                    box != null -> {
                        onCheckbox?.invoke(box)
                        return true
                    }
                    link != null -> {
                        if (event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) onLink?.invoke(link)
                        return true
                    }
                    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() -> onTextTap?.invoke()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                val pressed = pressedBox != null || pressedLink != null
                pressedBox = null
                pressedLink = null
                if (pressed) return true
            }
        }
        return super.onTouchEvent(event)
    }

    private companion object {
        const val BLINK_MS = 500L
    }
}

/** Replacing [Triple.first] until [Triple.second] in [old] with [Triple.third] gives [new]: the part between their shared ends. */
internal fun textEdit(old: String, new: String): Triple<Int, Int, String> {
    var p = 0
    val most = minOf(old.length, new.length)
    while (p < most && old[p] == new[p]) p++
    var s = 0
    while (s < old.length - p && s < new.length - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
    return Triple(p, old.length - s, new.substring(p, new.length - s))
}

/**
 * Gives every line of the paragraph exactly [height] px, with the text centred by a typical Latin font's ascent and
 * descent. The bundled Myanmar font's own metrics are far taller and would sit Latin text low.
 */
private class HeightSpan(private val height: Int, private val size: Float) : LineHeightSpan {
    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
        val ascent = size * 0.928f
        val descent = size * 0.244f
        val above = ((height - ascent - descent) / 2f + ascent).roundToInt()
        fm.ascent = -above
        fm.descent = height - above
        fm.top = fm.ascent
        fm.bottom = fm.descent
    }
}

private class WeightSpan(private val weight: Int) : MetricAffectingSpan() {
    override fun updateDrawState(paint: TextPaint) = apply(paint)

    override fun updateMeasureState(paint: TextPaint) = apply(paint)

    private fun apply(paint: TextPaint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            paint.typeface = Typeface.create(paint.typeface ?: Typeface.DEFAULT, weight, paint.typeface?.isItalic == true)
        } else if (weight >= 600) {
            paint.isFakeBoldText = true
        }
    }
}

private fun withAlpha(color: Int, alpha: Float): Int =
    ((color ushr 24) * alpha).roundToInt().coerceIn(0, 255) shl 24 or (color and 0xFFFFFF)

private val CaretInset = 9.dp
internal val FindMark = Color(0xFFD0A215)
internal const val FIND_ALPHA = 0.4f
internal const val FIND_CURRENT_ALPHA = 0.65f
internal val TextPaddingH = 20.dp
internal val TextPaddingV = 4.dp
