package com.aungheinmin.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// org.json is part of Android, so these run on Robolectric rather than the stubbed android.jar.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RichDocJsonTest {
    private val sample = RichDoc(
        listOf(
            RichLine("Team offsite"),
            RichLine("Agenda", style = LineStyle.HEADING),
            RichLine("Wins", list = ListKind.NUMBER, indent = 2),
            RichLine("Decide", marks = listOf(1, 1, 0x31, 0x31, 0x30, 0), list = ListKind.DASH),
            RichLine("Charger", check = true, quote = true),
            RichLine("wifi", style = LineStyle.MONOSPACED),
            RichLine(""),
        ),
    )

    @Test
    fun aDocRoundTrips() {
        assertEquals(sample, parseRichDoc(sample.toJson()))
    }

    @Test
    fun marksAndColorsAreStoredAsSeparateRuns() {
        val json = RichDoc(listOf(RichLine("Decide", marks = listOf(1, 1, 0x31, 0x31, 0x30, 0)))).toJson()
        assertEquals(
            """{"v":1,"blocks":[{"text":"Decide","marks":[[0,4,1]],"colors":[[2,5,3]]}]}""",
            json,
        )
    }

    @Test
    fun defaultsAreLeftOut() {
        assertEquals("""{"v":1,"blocks":[{"text":"Plain"},{"text":"Box","check":false}]}""",
            RichDoc(listOf(RichLine("Plain"), RichLine("Box", check = false))).toJson())
    }

    @Test
    fun unknownBlocksAreSkippedAndBadJsonFallsBackToTheBody() {
        val doc = parseRichDoc("""{"v":1,"blocks":[{"text":"A"},{"type":"chart","bars":[1]},{"text":"B"}]}""")
        assertEquals(listOf("A", "B"), doc!!.lines.map { it.text })
        assertNull(parseRichDoc("not json"))
        assertEquals(RichDoc.fromBody("☐ Pack"), loadRichDoc("☐ Pack", "not json"))
    }

    @Test
    fun tablesAndDrawingsRoundTrip() {
        val doc = RichDoc(
            listOf(
                RichLine("Trip budget"),
                RichLine.of(TableBlock(listOf(listOf("Item", "Cost"), listOf("Gas", "$62")))),
                RichLine(""),
                RichLine.of(DrawingBlock(listOf(Stroke(StrokeTool.PEN, InkColor.INK, 0.01f, listOf(0.1f, 0.2f, 0.3f, 0.4f))), 0.6f)),
                RichLine("End", style = LineStyle.HEADING),
            ),
        )
        assertEquals(doc, parseRichDoc(doc.toJson()))
        assertNotNull(doc.docJsonOrNull())
    }

    @Test
    fun aTableIsStoredAsItsRows() {
        val doc = RichDoc(listOf(RichLine("T"), RichLine.of(TableBlock(listOf(listOf("a", "b"), listOf("", ""))))))
        assertEquals(
            """{"v":1,"blocks":[{"text":"T"},{"type":"table","rows":[["a","b"],["",""]]}]}""",
            doc.toJson(),
        )
    }

    @Test
    fun strokesAreStoredAsVectors() {
        val stroke = Stroke(StrokeTool.MARKER, InkColor.RED, 0.045f, listOf(0.1f, 0.25f, 0.5f, 0.5f))
        val json = strokeJson(stroke)
        assertEquals("""{"tool":"marker","color":"red","width":0.045,"points":[0.1,0.25,0.5,0.5]}""", json.toString())
        assertEquals(stroke, strokeOf(json))
    }

    @Test
    fun brokenBlocksAreRepairedOrSkipped() {
        val doc = parseRichDoc(
            """{"v":1,"blocks":[{"text":"A"},{"type":"table","rows":[["x","y"],["z"]]},{"type":"table","rows":[]},""" +
                """{"type":"drawing","strokes":[{"tool":"laser","color":"gold","points":[0.1,0.2,0.3]}]},""" +
                """{"text":"B\uFFFC"}]}""",
        )!!
        assertEquals(TableBlock(listOf(listOf("x", "y"), listOf("z", ""))), doc.lines[1].embed)
        assertEquals(DrawingBlock(listOf(Stroke(StrokeTool.PEN, InkColor.INK, 0.01f, listOf(0.1f, 0.2f)))), doc.lines[2].embed)
        assertEquals(listOf("A", EMBED_CHAR.toString(), EMBED_CHAR.toString(), "B"), doc.lines.map { it.text })
    }

    @Test
    fun docsFromBeforeTablesStillParse() {
        val doc = parseRichDoc("""{"v":1,"blocks":[{"text":"Trip"},{"text":"Pack","check":false},{"text":"Go","list":"bullet"}]}""")!!
        assertEquals(listOf("Trip", "Pack", "Go"), doc.lines.map { it.text })
        assertEquals(emptyList<Int>(), doc.embedLines)
        assertEquals("Trip\n☐ Pack\n• Go", doc.body)
    }

    @Test
    fun customColorsKeepTheirRgb() {
        val teal = Marks.customColor(0x12AB9C)
        val doc = RichDoc(listOf(RichLine("Hi", marks = listOf(Marks.withColor(Marks.BOLD, teal), 0))))
        val json = doc.toJson()
        assertEquals("""{"v":1,"blocks":[{"text":"Hi","marks":[[0,1,1]],"colors":[[0,1,${teal}]]}]}""", json)
        val parsed = parseRichDoc(json)!!
        assertEquals(doc, parsed)
        assertEquals(teal, Marks.color(parsed.lines[0].marks[0]))
    }

    @Test
    fun outOfRangeRunsAreClipped() {
        val doc = parseRichDoc("""{"v":1,"blocks":[{"text":"Hi","marks":[[1,9,2]],"colors":[[0,1,99]],"indent":12}]}""")!!
        assertEquals(listOf(Marks.withColor(0, 5), Marks.ITALIC), doc.lines[0].marks)
        assertEquals(MAX_INDENT, doc.lines[0].indent)
    }

    @Test
    fun plainNotesStayPlain() {
        val doc = loadRichDoc("Trip\n☐ Pack\n☑ Book", null)
        assertNull(doc.docJsonOrNull())
        assertEquals("Trip\n☐ Pack\n☑ Book", doc.body)
        assertNotNull(parseRichDoc("""{"v":1,"blocks":[{"text":"Hi","style":"title"}]}""")!!.docJsonOrNull())
    }

    @Test
    fun theTitleKeepsItsTextColorsForTheList() {
        val doc = """{"v":1,"blocks":[{"text":""},{"text":"  Trip plan","colors":[[2,6,3]]},{"text":"more","colors":[[0,4,1]]}]}"""
        assertEquals(listOf(3, 3, 3, 3, 0, 0, 0, 0, 0), titleColors("\n  Trip plan\nmore", doc))
        val onlyBody = """{"v":1,"blocks":[{"text":"Trip"},{"text":"more","colors":[[0,4,1]]}]}"""
        assertNull(titleColors("Trip\nmore", onlyBody))
        assertNull(titleColors("Trip", null))
    }
}
