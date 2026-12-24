package com.aungheinmin.notes.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The doc column holds `{"v":1,"blocks":[...]}`. A block without a `type` is a line of text:
 *
 * `{"text":"Pack","style":"heading","list":"bullet","check":false,"quote":true,"indent":1,
 *   "marks":[[0,4,1]],"colors":[[0,2,3]]}`
 *
 * Every key but `text` is left out when it holds its default. `marks` and `colors` are runs of
 * `[start, end, value]` over the line's characters, end exclusive: `marks` holds the [Marks] style bits and
 * `colors` the text color as [Marks.color] reads it. Other kinds of block carry a `type`, and a reader that doesn't know a type skips the
 * block:
 *
 * `{"type":"table","rows":[["Item","Cost"],["Gas","$62"]]}`
 *
 * `{"type":"drawing","aspect":0.6,"strokes":[{"tool":"pen","color":"ink","width":0.01,"points":[0.1,0.2,0.3,0.2]}]}`
 *
 * Stroke points are x, y pairs and the width a line width, all as fractions of the canvas width; `aspect` is the
 * canvas height over its width.
 */
private const val VERSION = 1

fun RichDoc.toJson(): String {
    val blocks = JSONArray()
    for (line in lines) {
        val embed = line.embed
        if (embed != null) {
            blocks.put(embedJson(embed))
            continue
        }
        val o = JSONObject().put("text", line.text)
        line.style?.let { o.put("style", it.key) }
        line.list?.let { o.put("list", it.key) }
        line.check?.let { o.put("check", it) }
        if (line.quote) o.put("quote", true)
        if (line.indent > 0) o.put("indent", line.indent)
        runs(line.marks) { it and Marks.STYLE_BITS }?.let { o.put("marks", it) }
        runs(line.marks) { Marks.color(it) }?.let { o.put("colors", it) }
        blocks.put(o)
    }
    return JSONObject().put("v", VERSION).put("blocks", blocks).toString()
}

private fun embedJson(embed: Embed): JSONObject = when (embed) {
    is TableBlock -> JSONObject()
        .put("type", "table")
        .put("rows", JSONArray().apply { embed.rows.forEach { put(JSONArray(it)) } })
    is DrawingBlock -> JSONObject()
        .put("type", "drawing")
        .put("aspect", decimal(embed.aspect))
        .put("strokes", JSONArray().apply { embed.strokes.forEach { put(strokeJson(it)) } })
}

fun strokeJson(stroke: Stroke): JSONObject = JSONObject()
    .put("tool", stroke.tool.key)
    .put("color", stroke.color.key)
    .put("width", decimal(stroke.width))
    .put("points", JSONArray().apply { stroke.points.forEach { put(decimal(it)) } })

private fun decimal(v: Float): Double = Math.round(v.toDouble() * 10_000) / 10_000.0

private inline fun runs(codes: List<Int>, value: (Int) -> Int): JSONArray? {
    var out: JSONArray? = null
    var i = 0
    while (i < codes.size) {
        val v = value(codes[i])
        var j = i + 1
        while (j < codes.size && value(codes[j]) == v) j++
        if (v != 0) (out ?: JSONArray().also { out = it }).put(JSONArray().put(i).put(j).put(v))
        i = j
    }
    return out
}

/** Null when [json] isn't a doc this version can read. */
fun parseRichDoc(json: String): RichDoc? = try {
    val blocks = JSONObject(json).getJSONArray("blocks")
    val lines = (0 until blocks.length()).mapNotNull { i ->
        val o = blocks.getJSONObject(i)
        when (o.optString("type", "text")) {
            "text" -> lineOf(o)
            "table" -> tableOf(o)?.let(RichLine::of)
            "drawing" -> RichLine.of(drawingOf(o))
            else -> null
        }
    }
    RichDoc(lines.ifEmpty { listOf(RichLine()) })
} catch (e: JSONException) {
    null
}

private fun tableOf(o: JSONObject): TableBlock? {
    val rows = o.optJSONArray("rows") ?: return null
    val cells = (0 until rows.length()).mapNotNull { r ->
        rows.optJSONArray(r)?.let { row -> (0 until row.length()).map { row.optString(it).replace('\n', ' ') } }
    }
    val columns = cells.maxOfOrNull { it.size } ?: 0
    if (columns == 0) return null
    return TableBlock(cells.map { it + List(columns - it.size) { "" } })
}

private fun drawingOf(o: JSONObject): DrawingBlock {
    val strokes = o.optJSONArray("strokes")
    val list = if (strokes == null) emptyList() else (0 until strokes.length()).mapNotNull { strokes.optJSONObject(it)?.let(::strokeOf) }
    val aspect = o.optDouble("aspect", DrawingBlock.DEFAULT_ASPECT.toDouble()).toFloat()
    return DrawingBlock(list, if (aspect.isFinite() && aspect > 0f) aspect.coerceIn(0.1f, 4f) else DrawingBlock.DEFAULT_ASPECT)
}

fun strokeOf(o: JSONObject): Stroke? {
    val points = o.optJSONArray("points") ?: return null
    val values = (0 until points.length() / 2 * 2).map { points.optDouble(it).toFloat() }
    if (values.isEmpty() || values.any { !it.isFinite() }) return null
    return Stroke(
        tool = StrokeTool.entries.firstOrNull { it.key == o.optString("tool") } ?: StrokeTool.PEN,
        color = InkColor.entries.firstOrNull { it.key == o.optString("color") } ?: InkColor.INK,
        width = o.optDouble("width", 0.01).toFloat().takeIf { it.isFinite() && it > 0f } ?: 0.01f,
        points = values,
    )
}

private fun lineOf(o: JSONObject): RichLine {
    val text = o.optString("text").replace('\n', ' ').replace(EMBED_CHAR.toString(), "")
    val codes = IntArray(text.length)
    o.optJSONArray("marks")?.let { applyRuns(it, codes) { code, v -> code or (v and Marks.STYLE_BITS) } }
    o.optJSONArray("colors")?.let {
        applyRuns(it, codes) { code, v -> Marks.withColor(code, Marks.validColor(v)) }
    }
    val list = ListKind.entries.firstOrNull { it.key == o.optString("list") }
    return RichLine(
        text = text,
        marks = codes.toList(),
        style = LineStyle.entries.firstOrNull { it.key == o.optString("style") },
        list = list,
        check = if (list == null && o.has("check")) o.optBoolean("check") else null,
        quote = o.optBoolean("quote"),
        indent = o.optInt("indent").coerceIn(0, MAX_INDENT),
    )
}

private inline fun applyRuns(runs: JSONArray, codes: IntArray, apply: (Int, Int) -> Int) {
    for (k in 0 until runs.length()) {
        val run = runs.optJSONArray(k) ?: continue
        val start = run.optInt(0).coerceIn(0, codes.size)
        val end = run.optInt(1).coerceIn(start, codes.size)
        val v = run.optInt(2)
        for (i in start until end) codes[i] = apply(codes[i], v)
    }
}

/** The note's content as the editor sees it: the doc when there is one, else the plain body. */
/**
 * The text color of each character of [noteTitle], from the note's rich [doc]; null when the title has none, which
 * is nearly every note, so those skip parsing.
 */
fun titleColors(body: String, doc: String?): List<Int>? {
    if (doc == null || "\"colors\"" !in doc) return null
    val title = noteTitle(body) ?: return null
    val line = parseRichDoc(doc)?.lines?.firstOrNull { it.embed == null && it.text.isNotBlank() } ?: return null
    val start = line.text.indexOf(title)
    if (start < 0) return null
    val colors = List(title.length) { Marks.color(line.marks.getOrElse(start + it) { 0 }) }
    return colors.takeIf { c -> c.any { it != 0 } }
}

fun loadRichDoc(body: String, doc: String?): RichDoc = doc?.let(::parseRichDoc) ?: RichDoc.fromBody(body)

/** What to store in the doc column: null keeps a note without formatting plain. */
fun RichDoc.docJsonOrNull(): String? = if (isRich) toJson() else null
