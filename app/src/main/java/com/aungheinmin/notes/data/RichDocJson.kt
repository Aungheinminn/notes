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
 * `colors` the text color. Other kinds of block carry a `type` (`"table"`, `"drawing"`); a reader that doesn't
 * know a type skips the block.
 */
private const val VERSION = 1

fun RichDoc.toJson(): String {
    val blocks = JSONArray()
    for (line in lines) {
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
        if (o.has("type") && o.optString("type") != "text") null else lineOf(o)
    }
    RichDoc(lines.ifEmpty { listOf(RichLine()) })
} catch (e: JSONException) {
    null
}

private fun lineOf(o: JSONObject): RichLine {
    val text = o.optString("text").replace('\n', ' ')
    val codes = IntArray(text.length)
    o.optJSONArray("marks")?.let { applyRuns(it, codes) { code, v -> code or (v and Marks.STYLE_BITS) } }
    o.optJSONArray("colors")?.let {
        applyRuns(it, codes) { code, v -> Marks.withColor(code, v.coerceIn(0, Marks.TEXT_COLORS - 1)) }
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
fun loadRichDoc(body: String, doc: String?): RichDoc = doc?.let(::parseRichDoc) ?: RichDoc.fromBody(body)

/** What to store in the doc column: null keeps a note without formatting plain. */
fun RichDoc.docJsonOrNull(): String? = if (isRich) toJson() else null
